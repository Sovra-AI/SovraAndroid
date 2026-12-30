/*
 * The Code tab: Sovra's coding helper, working in a project on the computer.
 *
 * One clean tonal bar names the project and offers quick pane switches (Talk, Projects, Files,
 * Review, Git, Terminal, Live, More). On foldables and tablets (>= 660 dp inner width) any
 * companion pane opens side-by-side beside the conversation with a hinge-safe center gutter.
 * On compact phones every pane keeps the conversation one tap away with a floating tonal
 * composer and keyboard-safe layout. Everything is read from what Sovra shows and done by
 * pressing Sovra's own controls.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.CodeChange
import ai.sovra.remote.protocol.CodeComposer
import ai.sovra.remote.protocol.CodeConversation
import ai.sovra.remote.protocol.CodeDocument
import ai.sovra.remote.protocol.CodeEntry
import ai.sovra.remote.protocol.CodeFiles
import ai.sovra.remote.protocol.CodeGitMap
import ai.sovra.remote.protocol.CodeGoal
import ai.sovra.remote.protocol.CodeGoalChoice
import ai.sovra.remote.protocol.CodeLiveOutput
import ai.sovra.remote.protocol.CodeProjectEntry
import ai.sovra.remote.protocol.CodeProjects
import ai.sovra.remote.protocol.CodeQueuedMessage
import ai.sovra.remote.protocol.CodeReviewPanel
import ai.sovra.remote.protocol.CodeScreen
import ai.sovra.remote.protocol.CodeSessionHeading
import ai.sovra.remote.protocol.CodeStart
import ai.sovra.remote.protocol.CodeTerminalPanel
import ai.sovra.remote.protocol.CodeViewer
import ai.sovra.remote.protocol.CodeWorking
import ai.sovra.remote.protocol.GOAL_CHOICE
import ai.sovra.remote.protocol.GoalState
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.Intent
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.PlanItem
import ai.sovra.remote.protocol.QueuedDelivery
import ai.sovra.remote.protocol.SavedOutput
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.agentsIn
import ai.sovra.remote.protocol.codeModelChoices
import ai.sovra.remote.protocol.codeMore
import ai.sovra.remote.protocol.codeScreen
import ai.sovra.remote.protocol.fillCodeBox
import ai.sovra.remote.protocol.folderOf
import ai.sovra.remote.protocol.isComputerOnlyLiveButton
import ai.sovra.remote.protocol.openCodeFolder
import ai.sovra.remote.protocol.openCodeGitMap
import ai.sovra.remote.protocol.openCodePage
import ai.sovra.remote.protocol.openCodeProject
import ai.sovra.remote.protocol.openCodeReview
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.replyInCode
import ai.sovra.remote.protocol.showCodeConversation
import ai.sovra.remote.protocol.showCodeFiles
import ai.sovra.remote.protocol.showCodeProjects
import ai.sovra.remote.protocol.stopCode
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.rememberTextMeasurer

/** Which part of Code the phone is showing. The conversation is home. */
enum class CodePane { Talk, Projects, Files, File, Review, Git, Terminal, Live, More }

private data class Sent(val text: String, /** `updatedAt` when sending finished. */ val doneAt: Long?)

private val Mono get() = Type.caption.copy(fontFamily = FontFamily.Monospace)

/** Below this much height for the conversation, the pinned card and the box come first. */
private val SHORT = 420.dp

/** What the message box needs under a pinned card when height is short. */
private val BOX_ROOM = 76.dp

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
) {
    val state by store.state.collectAsState()
    val agents by store.agents.state.collectAsState()
    val board = agents.board
    val currentAgent = board?.agents?.firstOrNull { it.id == snapshot.codeSession }
    val projectFolder = currentAgent?.let { board.folderOf(it) }
    val code = remember(snapshot) { codeScreen(snapshot) }
    var pane by rememberSaveable { mutableStateOf(startPane) }
    val busy = !live || state.working
    val press: (UiElement) -> Unit = { element -> store.launch { store.perform { pressInCode(it, element.ref()) } } }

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
    if (code == null) {
        Column(Modifier.fillMaxSize()) {
            PageBird()
            PullToUpdate(onUpdate = { store.pullScreen() }, Modifier.weight(1f).fillMaxWidth()) {
                Waiting(
                    if (opened && !state.working) "Code did not open on your computer. Make sure Sovra’s main window is open there." else "Opening Code on your computer…",
                    spinning = !opened || state.working,
                )
            }
        }
        return
    }

    // Bring the part the phone shows to the front on the computer, once per change of part.
    LaunchedEffect(pane, live) {
        if (!live) return@LaunchedEffect
        when (pane) {
            CodePane.Talk -> if (code.conversation == null && code.start == null) store.perform { showCodeConversation(it) }
            CodePane.Projects -> if (code.projects == null) store.perform { showCodeProjects(it) }
            CodePane.Files -> if (code.files == null) store.perform { showCodeFiles(it) }
            CodePane.File -> Unit
            CodePane.Review -> if (code.review == null && code.bar.review != null) store.perform { openCodeReview(it) }
            CodePane.Git -> if (code.gitMap == null && code.bar.git != null) store.perform { openCodeGitMap(it) }
            CodePane.Terminal -> Unit
            CodePane.Live -> Unit
            CodePane.More -> if (code.more == null) code.bar.more?.let { more -> store.act(Intent.Click(more.ref())) }
        }
    }
    val leaveMore: () -> Unit = {
        pane = CodePane.Talk
        if (code.more != null) code.bar.more?.let(press)
    }

    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val multiPane = maxWidth >= CODE_SPLIT_WIDTH
        val showHeader = maxHeight >= Layout.control * 4.5f
        // In a low window one row is left for the parts, as nothing else would carry the bird there.
        // Typing has the whole height: the row is back when the keyboard closes.
        val showParts = showHeader || (LocalBird.current != null && !WindowInsets.isImeVisible)
        val showSidePane = multiPane && pane != CodePane.Talk
        // The bird goes beside the project's name while that keeps room to be read, and otherwise beside the parts.
        val showProject = showHeader && (pane == CodePane.Talk || multiPane)
        val board = code.bar.runsOn?.let { boardName(it) }
        val measurer = rememberTextMeasurer()
        val scale = LocalDensity.current
        val boardRoom = remember(board, scale) {
            if (board == null) 0.dp else with(scale) { measurer.measure(board, Type.caption).size.width.toDp() } + 48.dp
        }
        val birdByProject = showProject && maxWidth - boardRoom - Layout.control * 2 >= PROJECT_ROOM

        val sideContent: @Composable () -> Unit = {
            when (pane) {
                CodePane.Talk -> Unit
                CodePane.Projects -> Projects(
                    store, code.projects, currentAgent?.project?.ifBlank { null } ?: code.bar.project, busy, press,
                    currentFolder = projectFolder,
                    starting = code.start,
                    onProjectAgents = onProjectAgents,
                    onBack = { pane = CodePane.Talk },
                    onOpen = { title ->
                        pane = CodePane.Talk
                        store.launch { store.perform { openCodeProject(it, title) } }
                    },
                )
                CodePane.Files -> Files(
                    store, code.files, code.bar.project, busy, press,
                    onBack = { pane = CodePane.Talk },
                    onOpen = { element ->
                        pane = CodePane.File
                        press(element)
                    },
                )
                CodePane.File -> {
                    var read by remember { mutableStateOf(false) }
                    LaunchedEffect(code.viewer == null) {
                        if (code.viewer != null) read = true else if (read) pane = CodePane.Files
                    }
                    Viewer(code.viewer, busy, press, onBack = { pane = CodePane.Files })
                }
                CodePane.Review -> ReviewPane(
                    store = store,
                    review = code.review,
                    available = code.bar.review != null,
                    busy = busy,
                    press = press,
                    onOpenOnComputer = { store.launch { store.perform { openCodeReview(it) } } },
                    onBack = {
                        code.review?.close?.let(press)
                        pane = CodePane.Talk
                    },
                )
                CodePane.Git -> GitPane(
                    store = store,
                    gitMap = code.gitMap,
                    available = code.bar.git != null,
                    busy = busy,
                    press = press,
                    onOpenOnComputer = { store.launch { store.perform { openCodeGitMap(it) } } },
                    onBack = { pane = CodePane.Talk },
                )
                CodePane.Terminal -> TerminalPane(
                    terminal = code.terminal,
                    busy = busy,
                    press = press,
                    onBack = { pane = CodePane.Talk },
                )
                CodePane.Live -> LiveOutputPane(
                    liveOutput = code.liveOutput,
                    seeRunning = code.bar.seeRunning,
                    busy = busy,
                    press = press,
                    onBack = { pane = CodePane.Talk },
                )
                CodePane.More -> {
                    val group = code.more
                    var shown by remember { mutableStateOf(false) }
                    LaunchedEffect(group == null) {
                        if (group != null) shown = true else if (shown) pane = CodePane.Talk
                    }
                    if (group == null) Waiting("Opening this project’s settings…", spinning = true)
                    else CodeMoreSheet(
                        store, remember(snapshot) { codeMore(snapshot, group) },
                        remember(snapshot) { codeModelChoices(snapshot.elements) }, code.composer,
                        session = snapshot.codeSession, fallbackName = agentTitle ?: code.bar.project,
                        busy = busy, press = press, onClose = leaveMore,
                    )
                }
            }
        }

        val talkContent: @Composable () -> Unit = {
            ProjectOutputs(
                store,
                snapshot.codeSession,
                live && code.conversation?.working == null && code.conversation?.waiting == null,
                code.conversation?.entries?.size,
                livePreview = code.conversation?.entries?.asReversed()?.takeWhile { it !is CodeEntry.Request }
                    ?.filterIsInstance<CodeEntry.Note>()?.firstOrNull { live && it.text.startsWith("Visual preview · step ") }?.text,
                externalReload = outputReload,
            ) { previews ->
                Talk(
                    store, code, busy, live, press, snapshot.codeSession, previews,
                    fallbackAgent = agent,
                    onProjects = { pane = CodePane.Projects },
                    onOpenMore = { pane = CodePane.More },
                )
            }
        }

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (showProject) {
                ProjectBar(
                    withBird = birdByProject,
                    project = currentAgent?.project?.ifBlank { null } ?: code.bar.project,
                    runsOn = code.bar.runsOn,
                    canSet = code.bar.more != null,
                    disabled = busy,
                    onProjects = { pane = CodePane.Projects },
                    onRunsOn = { code.bar.runsOn?.let { press(it.element) } },
                    onMore = { pane = CodePane.More },
                )
            }
            if (showParts) {
                PaneChipsBar(
                    withBird = !birdByProject,
                    selected = if (pane == CodePane.File) CodePane.Files else pane,
                    code = code,
                    onSelect = { next ->
                        if (next == CodePane.More && pane == CodePane.More) leaveMore()
                        else pane = next
                    },
                )
            }
            code.busy?.let { doing ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = LocalPalette.current.ring, strokeWidth = 2.dp)
                    SText(doing, style = Type.caption, tone = TextTone.Secondary)
                }
            }
            code.problem?.let { problem ->
                NoticeBanner(Tone.Danger, problem)
                code.retry?.let { retry ->
                    SButton("Try again", { press(retry) }, compact = true, enabled = !busy)
                }
            }
            PullToUpdate(
                onUpdate = {
                    store.pullScreen()
                    outputReload += 1
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                if (multiPane) {
                    CodePanes(
                        modifier = Modifier.fillMaxSize(),
                        hasDetail = showSidePane,
                        split = showSidePane,
                        conversation = talkContent,
                        detailLeading = true,
                    ) {
                        if (showSidePane) {
                            val p = LocalPalette.current
                            Surface(
                                modifier = Modifier.fillMaxSize(),
                                shape = RoundedCornerShape(Radius.card),
                                color = p.canvas,
                                border = BorderStroke(0.5.dp, p.hairline),
                            ) {
                                Box(Modifier.fillMaxSize().padding(12.dp)) {
                                    sideContent()
                                }
                            }
                        }
                    }
                } else {
                    if (pane == CodePane.Talk) talkContent() else sideContent()
                }
            }
        }
    }
}

@Composable
private fun Waiting(text: String, spinning: Boolean) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.small, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (spinning) CircularProgressIndicator(color = LocalPalette.current.ring)
        SText(text, Modifier.padding(horizontal = Space.large), tone = TextTone.Secondary)
    }
}

/** The conversation is not what the computer shows right now: say what is, and offer the way back. */
@Composable
private fun Elsewhere(what: String, busy: Boolean, action: String, onReturn: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (busy) CircularProgressIndicator(color = LocalPalette.current.ring)
        SText(what, Modifier.padding(horizontal = Space.large), tone = TextTone.Secondary)
        SButton(action, onReturn, variant = ButtonVariant.Primary, enabled = !busy)
    }
}

/** Streamlined single tonal header: open project picker, optional board indicator, and settings. */
@Composable
private fun ProjectBar(
    withBird: Boolean,
    project: String?,
    runsOn: CodeAnswer?,
    canSet: Boolean,
    disabled: Boolean,
    onProjects: () -> Unit,
    onRunsOn: () -> Unit,
    onMore: () -> Unit,
) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
        if (withBird) PageBird()
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = Layout.control)
                .clip(RoundedCornerShape(Radius.field))
                .background(p.surfaceContainerLow)
                .clickable(enabled = !disabled, role = Role.Button, onClickLabel = "Choose a project", onClick = onProjects)
                .semantics(mergeDescendants = true) {
                    contentDescription = if (project != null) "Project $project. Choose another project" else "Choose a project"
                }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SIcon(SovraIcons.Folder, null, tint = p.link, size = 20.dp)
            SText(project ?: "Choose a project", Modifier.weight(1f), style = Type.label, maxLines = 1)
            SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 16.dp)
        }
        if (runsOn != null) {
            Box(
                Modifier
                    .heightIn(min = Layout.control)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(p.surfaceContainerHigh)
                    .clickable(enabled = !disabled && runsOn.element.disabled != true, role = Role.Button, onClickLabel = runsOn.label, onClick = onRunsOn)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
                    SIcon(SovraIcons.Chip, null, tint = p.link, size = 15.dp)
                    SText(boardName(runsOn), style = Type.caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
                }
            }
        }
        if (canSet) IconAction(SovraIcons.Settings, "More: name, model, how much it thinks and asks, and saving your work", onMore, enabled = !disabled)
    }
}

/** Where the project runs, without the words round its name. */
private fun boardName(runsOn: CodeAnswer) = runsOn.label.removePrefix("Runs on ").removeSuffix(". Change where it runs").trim().ifEmpty { "Board" }

/** What the project's name needs, with its picture and its arrow, to be worth reading. */
private val PROJECT_ROOM = 172.dp

private data class PaneChipItem(
    val pane: CodePane,
    val label: String,
    val badge: Boolean = false,
)

/** Scrollable pane chips keeping Talk, Projects, Files, Review, Git, Terminal, Live and More one tap away. */
@Composable
private fun PaneChipsBar(withBird: Boolean, selected: CodePane, code: CodeScreen, onSelect: (CodePane) -> Unit) {
    val p = LocalPalette.current
    val items = listOf(
        PaneChipItem(CodePane.Talk, "Talk"),
        PaneChipItem(CodePane.Projects, "Projects"),
        PaneChipItem(CodePane.Files, "Files"),
        PaneChipItem(CodePane.Review, "Review", badge = code.review != null),
        PaneChipItem(CodePane.Git, "Git", badge = code.gitMap != null),
        PaneChipItem(CodePane.Terminal, "Terminal", badge = code.terminal != null),
        PaneChipItem(CodePane.Live, "Live", badge = code.liveOutput != null),
        PaneChipItem(CodePane.More, "More"),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalAlignment = Alignment.CenterVertically) {
        if (withBird) PageBird()
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Space.snug),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val chosen = item.pane == selected
                val shape = RoundedCornerShape(Radius.pill)
                Row(
                    Modifier
                        .heightIn(min = Layout.control)
                        .clip(shape)
                        .background(if (chosen) p.selection else p.surfaceContainerLow)
                        .clickable(role = Role.Tab, onClickLabel = item.label) { onSelect(item.pane) }
                        .semantics { this.selected = chosen }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.compact),
                ) {
                    if (item.badge && !chosen) StatusDot(p.link)
                    SText(
                        item.label,
                        style = Type.caption.copy(fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium),
                        tone = if (chosen) TextTone.Link else TextTone.Secondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** A title with a way back, for the parts that open over or beside the conversation. */
@Composable
private fun PaneTitle(title: String, back: String, onBack: () -> Unit, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
        IconAction(SovraIcons.Back, back, onBack)
        Column(Modifier.weight(1f)) {
            SText(title, Modifier.semantics { heading() }, style = Type.sectionTitle, maxLines = 1)
            subtitle?.let { SText(it, style = Type.caption, tone = TextTone.Secondary, maxLines = 1) }
        }
        trailing?.invoke()
    }
}

// ---------------------------------------------------------------------------------------
// The conversation
// ---------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Talk(
    store: RemoteStore,
    code: CodeScreen,
    busy: Boolean,
    live: Boolean,
    press: (UiElement) -> Unit,
    session: String?,
    previews: List<SavedOutput>,
    fallbackAgent: String?,
    onProjects: () -> Unit,
    onOpenMore: () -> Unit,
) {
    val state by store.state.collectAsState()
    val talk = code.conversation
    val composer = code.composer
    val draftKey = "code:${session}"
    var draft by rememberSaveable(draftKey) { mutableStateOf(store.drafts[draftKey].orEmpty()) }
    androidx.compose.runtime.SideEffect {
        if (draft.isEmpty()) store.drafts.remove(draftKey) else store.drafts[draftKey] = draft
    }
    var sent by remember { mutableStateOf<Sent?>(null) }
    val density = LocalDensity.current
    var composerHeight by remember { mutableStateOf(BOX_ROOM) }
    var composerFocused by remember { mutableStateOf(false) }

    LaunchedEffect(state.updatedAt, sent) {
        val done = sent?.doneAt ?: return@LaunchedEffect
        if (state.updatedAt > done) sent = null
    }

    if (talk == null) {
        val start = code.start
        if (start != null) Start(store, start, busy, press, onProjects)
        else Elsewhere(
            what = when {
                code.overview != null -> "Your computer is showing your sessions."
                code.projects != null -> "Your computer is showing your projects."
                code.viewer != null -> "Your computer is showing a file."
                code.files != null -> "Your computer is showing this project’s files."
                code.review != null -> "Your computer is showing Review changes."
                code.gitMap != null -> "Your computer is showing Git history."
                else -> "Your computer is showing another part of Code."
            },
            busy = busy,
            action = if (code.overview != null && code.bar.agents == null) "Choose a project" else "Show the conversation",
            onReturn = {
                if (code.overview != null && code.bar.agents == null) onProjects()
                else store.launch { store.perform { showCodeConversation(it) } }
            },
        )
        return
    }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || busy || sent != null) return
        sent = Sent(text, null)
        draft = ""
        store.launch {
            if (store.sendCode(text)) sent = Sent(text, System.currentTimeMillis()) else {
                sent = null
                draft = text
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val short = maxHeight < SHORT
        val waiting = talk.waiting
        val pinned = waiting != null || talk.working != null
        val room = (maxHeight - composerHeight - Space.small * 2).coerceAtLeast(0.dp)
        // Fixed geometry threshold: never multiply by fontScale so large text on tablets still splits.
        val split = pinned && maxWidth >= CODE_SPLIT_WIDTH
        val limit = if (split) room else minOf(if (short) room else maxHeight * 0.55f, room, 380.dp)
        val reviewInComposer = composerFocused && waiting != null && limit < Layout.control
        val tight = room < Layout.control

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (tight) 0.dp else Space.small)) {
            if (!tight) {
                val heading = code.sessionHeading
                if (heading != null) {
                    SessionHeadingRow(heading, busy, press, onOpenMore)
                } else if (fallbackAgent != null) {
                    Row(
                        Modifier.semantics(mergeDescendants = true) { heading() },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.snug),
                    ) {
                        SIcon(SovraIcons.Sessions, null, tint = LocalPalette.current.link, size = 16.dp)
                        SText(fallbackAgent, Modifier.weight(1f), style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
                    }
                }
            }
            CodePanes(
                modifier = Modifier.weight(1f).fillMaxWidth().alpha(if (tight) 0f else 1f)
                    .then(if (tight) Modifier.clearAndSetSemantics {} else Modifier),
                hasDetail = pinned,
                split = split,
                conversation = {
                    if (talk.entries.isEmpty() && sent == null && talk.working == null && talk.plan.isEmpty()) {
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.small),
                            verticalArrangement = Arrangement.spacedBy(Space.small, Alignment.CenterVertically),
                        ) {
                            SText("What should the helper do?", Modifier.semantics { heading() }, style = Type.pageTitle)
                            SText(
                                "Say what to build or change in ${code.bar.project ?: "this project"}. The helper works on your computer and shows each step here.",
                                tone = TextTone.Secondary,
                            )
                        }
                    } else {
                        Conversation(talk, sent, code.partial, busy || talk.working != null, press, store, session, previews)
                    }
                },
            ) {
                if (waiting != null) {
                    Asking(
                        waiting,
                        busy,
                        if (reviewInComposer) 0.dp else limit,
                        press = { button -> store.launch { store.perform { pressInCode(it, button.ref(), waiting) } } },
                        reply = { open, words -> store.launch { store.perform { replyInCode(it, open.ref(), words, waiting) } } },
                        collapsed = reviewInComposer,
                    )
                } else {
                    if (!tight) talk.working?.let { Working(it, compact = short) }
                }
            }
            Column(
                Modifier.onSizeChanged { composerHeight = with(density) { it.height.toDp() } },
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (!reviewInComposer && !tight) {
                    val enabled = live && !busy
                    code.goalChoice?.let { GoalChoiceCard(it, enabled, press) }
                        ?: code.goalCard?.let { GoalCard(it, enabled, press) }
                    if (composer?.queued?.isNotEmpty() == true) {
                        QueuedMessagesStrip(composer.queued, enabled, press)
                    }
                }
                MessageBox(
                    draft = draft,
                    onDraft = { draft = it },
                    composer = composer,
                    run = code.bar.run,
                    deploy = code.bar.deploy,
                    live = live,
                    busy = busy,
                    canSend = live && !state.working && sent == null && draft.isNotBlank() && composer?.box != null,
                    onSend = ::send,
                    onStop = { store.launch { store.perform { stopCode(it) } } },
                    press = press,
                    pills = !(short && pinned),
                    reviewRequest = reviewInComposer,
                    onFocus = { composerFocused = it },
                )
            }
        }
    }
}

/** Inline session heading with Rename button right above the conversation. */
@Composable
private fun SessionHeadingRow(heading: CodeSessionHeading, busy: Boolean, press: (UiElement) -> Unit, onOpenMore: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.compact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        SIcon(SovraIcons.Sessions, null, tint = p.link, size = 16.dp)
        SText(heading.title, Modifier.weight(1f).semantics { heading() }, style = Type.label, maxLines = 1)
        heading.rename?.let { rename ->
            SButton(
                "Rename",
                {
                    press(rename)
                    onOpenMore()
                },
                compact = true,
                variant = ButtonVariant.Ghost,
                enabled = !busy && rename.disabled != true,
                says = "Rename ${heading.title}",
            )
        }
    }
}

/** Queued and waiting messages typed while the helper works. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QueuedMessagesStrip(queued: List<CodeQueuedMessage>, enabled: Boolean, press: (UiElement) -> Unit) {
    val p = LocalPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.card),
        // Not raised: the small coloured words on their tints would be too faint there.
        color = p.surfaceContainerLow,
        border = BorderStroke(0.5.dp, p.hairline),
    ) {
        Column(Modifier.fillMaxWidth()) {
            queued.forEachIndexed { index, message ->
                val (badgeLabel, badgeTint) = when (message.delivery) {
                    QueuedDelivery.NextStep -> "Next step" to p.link
                    QueuedDelivery.WhenDone -> "When done" to p.secondaryText
                    QueuedDelivery.Held -> "Held" to p.warning
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(Space.snug),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(badgeTint.copy(alpha = if (p.dark) 0.22f else 0.14f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            SText(badgeLabel, style = Type.caption.copy(color = badgeTint, fontWeight = FontWeight.SemiBold), maxLines = 1)
                        }
                        SText(message.text, Modifier.weight(1f), style = Type.caption, maxLines = 2)
                    }
                    if (message.sendNow != null || message.remove != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Space.small),
                            verticalArrangement = Arrangement.spacedBy(Space.compact),
                        ) {
                            message.sendNow?.let { sendNow ->
                                SButton(
                                    "Send now",
                                    { press(sendNow) },
                                    compact = true,
                                    variant = ButtonVariant.Primary,
                                    enabled = enabled && sendNow.disabled != true,
                                    says = "Send now: ${message.text}",
                                )
                            }
                            message.remove?.let { remove ->
                                SButton(
                                    "Remove",
                                    { press(remove) },
                                    compact = true,
                                    variant = ButtonVariant.Ghost,
                                    enabled = enabled && remove.disabled != true,
                                    says = "Remove queued message: ${message.text}",
                                )
                            }
                        }
                    }
                }
                if (index < queued.lastIndex) {
                    HorizontalDivider(Modifier.padding(start = 12.dp), thickness = 0.5.dp, color = p.hairline)
                }
            }
        }
    }
}

/** The goal the agent works toward, with what its state allows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalCard(goal: CodeGoal, enabled: Boolean, press: (UiElement) -> Unit) {
    val p = LocalPalette.current
    val tint = when (goal.state) {
        GoalState.Active -> p.link
        GoalState.Paused -> p.warning
        GoalState.Met -> p.success
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.control),
        color = p.surfaceContainerLow,
        border = BorderStroke(0.5.dp, p.hairline),
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(Space.snug),
        ) {
            Row(
                Modifier.semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                SIcon(SovraIcons.Check, null, tint = tint, size = 16.dp)
                SText(goal.status, Modifier.weight(1f), style = Type.caption, maxLines = 3)
            }
            if (goal.pause != null || goal.resume != null || goal.clear != null || goal.details != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                    goal.pause?.let { SButton("Pause", { press(it) }, compact = true, enabled = enabled, hint = "It stops working toward the goal until you resume it", says = "Pause goal") }
                    goal.resume?.let { SButton("Resume", { press(it) }, variant = ButtonVariant.Primary, compact = true, enabled = enabled, hint = "It carries on toward the goal", says = "Resume goal") }
                    goal.details?.let { SButton("Details", { press(it) }, variant = ButtonVariant.Ghost, compact = true, enabled = enabled, says = "Show goal details") }
                    goal.clear?.let { SButton("Clear", { press(it) }, variant = ButtonVariant.Ghost, compact = true, enabled = enabled, hint = "It no longer works toward this goal. What it has done stays", says = "Clear goal") }
                }
            }
        }
    }
}

/** Words given to an agent that already has a goal: join that goal, or start apart. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalChoiceCard(choice: CodeGoalChoice, enabled: Boolean, press: (UiElement) -> Unit) {
    Card {
        SText(GOAL_CHOICE, Modifier.semantics { heading() }, style = Type.label, tone = TextTone.Warning)
        choice.words?.let { SText(it, maxLines = 6) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            SButton("Add to its current goal", { press(choice.add) }, variant = ButtonVariant.Primary, compact = true, enabled = enabled, hint = "It goes on with its goal, now including these words")
            choice.separate?.let { SButton("Start it as a separate goal", { press(it) }, compact = true, enabled = enabled, hint = "A new session starts on this project. This session keeps its goal.") }
            choice.cancel?.let { SButton("Cancel", { press(it) }, variant = ButtonVariant.Ghost, compact = true, enabled = enabled, hint = "Keeps the words in the box on your computer", says = "Cancel and keep the words in the box") }
        }
    }
}

@Composable
private fun Conversation(talk: CodeConversation, sent: Sent?, partial: Boolean, busy: Boolean, press: (UiElement) -> Unit, store: RemoteStore, session: String?, previews: List<SavedOutput>) {
    val list = rememberLazyListState()
    val follow = rememberFollowEnd(list, session)
    LaunchedEffect(sent != null) { if (sent != null) follow.resume() }
    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize().nestedScroll(follow)) {
        if (partial) item(key = "partial") {
            SText("This conversation is very long. Its oldest parts are on your computer.", style = Type.caption, tone = TextTone.Muted)
        }
        items(talk.entries, key = { it.id }) { entry ->
            when (entry) {
                is CodeEntry.Request -> RequestBubble(
                    entry.text,
                    rewind = entry.rewind?.takeIf { !busy }?.let { button -> { press(button) } },
                    fork = entry.fork?.takeIf { !busy }?.let { button -> { press(button) } },
                )
                is CodeEntry.Reply -> Box(Modifier.semantics(mergeDescendants = true) { contentDescription = "The helper: ${entry.text}" }) { Markdown(entry.text) }
                is CodeEntry.Step -> StepRow(entry, busy, press)
                is CodeEntry.Note -> {
                    val item = previews.firstOrNull { it.title == entry.text }
                    if (session != null && item != null) CodePreview(store, session, item, previewCaption(talk, entry.id))
                    else SText(entry.text, style = Type.caption, tone = if (entry.problem) TextTone.Danger else TextTone.Secondary)
                }
            }
        }
        sent?.let { item(key = "sent") { RequestBubble(it.text, sending = it.doneAt == null) } }
        if (talk.plan.isNotEmpty()) item(key = "plan") { Plan(talk.plan) }
    }
}

private fun previewCaption(talk: CodeConversation, id: String): String {
    for (entry in talk.entries.drop(talk.entries.indexOfFirst { it.id == id } + 1)) {
        if (entry is CodeEntry.Request) return "Result preview"
        if (entry is CodeEntry.Note && entry.problem) return "Last successful preview"
    }
    return if (talk.working == null && talk.waiting == null) "Result preview" else "Visual preview"
}

@Composable
private fun RequestBubble(text: String, sending: Boolean = false, rewind: (() -> Unit)? = null, fork: (() -> Unit)? = null) {
    val p = LocalPalette.current
    var asking by remember { mutableStateOf(false) }
    if (asking && rewind != null) {
        AlertDialog(
            onDismissRequest = { asking = false },
            containerColor = p.surface,
            title = { Text("Go back to before this request?", color = p.text) },
            text = { Text("The files and the conversation are put back as they were before “$text”.", color = p.secondaryText) },
            confirmButton = { TextButton({ asking = false; rewind() }) { Text("Go back", color = p.danger) } },
            dismissButton = { TextButton({ asking = false }) { Text("Cancel", color = p.link) } },
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        val room = maxWidth
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (fork != null) IconAction(SovraIcons.Sessions, "Start a new session from before this request", fork)
            if (rewind != null) IconAction(SovraIcons.Undo, "Go back to before this request", { asking = true })
            Box(
                Modifier
                    .widthIn(max = room * 0.84f)
                    .alpha(if (sending) 0.6f else 1f)
                    .clip(RoundedCornerShape(topStart = Radius.card, topEnd = Radius.card, bottomStart = Radius.card, bottomEnd = Radius.small))
                    .background(p.userBubble)
                    .semantics(mergeDescendants = true) { contentDescription = if (sending) "Sending: $text" else "You: $text" }
                    .padding(horizontal = Space.medium, vertical = 10.dp),
            ) { SText(text) }
        }
    }
}

private fun stepIcon(step: CodeEntry.Step): ImageVector = when {
    step.waiting -> SovraIcons.Alert
    step.failed -> SovraIcons.Close
    step.running -> SovraIcons.Refresh
    else -> SovraIcons.Check
}

/** One step of the helper's work on a quiet tonal surface. */
@Composable
private fun StepRow(step: CodeEntry.Step, busy: Boolean, press: (UiElement) -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    val tint = when {
        step.waiting -> p.warning
        step.failed -> p.danger
        step.running -> p.link
        else -> p.success
    }
    val opens = step.open != null && !step.waiting
    val hint = when (step.open) {
        true -> "Hide the details"
        false -> "Show what changed"
        null -> null
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = if (step.waiting) p.warning.copy(alpha = if (p.dark) 0.14f else 0.10f) else p.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Layout.control)
                    .then(if (opens) Modifier.clickable(enabled = !busy, role = Role.Button, onClickLabel = hint) { press(step.element) } else Modifier)
                    .semantics(mergeDescendants = true) { contentDescription = "${step.what}. ${step.state}${step.hint?.let { ", $it" }.orEmpty()}" }
                    .padding(horizontal = 14.dp, vertical = Space.snug),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (step.running) CircularProgressIndicator(Modifier.size(16.dp), color = tint, strokeWidth = 2.dp) else SIcon(stepIcon(step), null, tint = tint, size = 16.dp)
                SText(step.what, Modifier.weight(1f), style = Mono, maxLines = 2)
                val trailing = step.hint ?: step.state.takeIf { it != "Done" }
                trailing?.let { SText(it, style = Type.caption, tone = if (step.failed) TextTone.Danger else TextTone.Secondary, maxLines = 1) }
                if (opens) SIcon(SovraIcons.Chevron, null, Modifier.rotate(if (step.open == true) 90f else 0f), tint = p.mutedText, size = 14.dp)
            }
            val change = step.change
            val output = step.output?.takeIf { it.isNotBlank() && change == null }
            if (!step.waiting && (step.note != null || change != null || output != null)) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    step.note?.let { SText(it, style = Type.caption, tone = if (step.refused) TextTone.Danger else TextTone.Secondary) }
                    step.changes.forEach { ChangeView(it) }
                    output?.let { Output(it) }
                }
            }
        }
    }
}

/** A change as a code review shows it: one line per row, added and removed marked. */
@Composable
private fun ChangeView(change: CodeChange, tall: Boolean = false) {
    val p = LocalPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.control),
        color = p.codeBackground,
        border = BorderStroke(0.5.dp, p.hairline),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(p.surfaceContainerHigh.copy(alpha = if (p.dark) 0.5f else 0.7f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SText(change.path, Modifier.weight(1f), style = Mono, tone = TextTone.Secondary, maxLines = 1)
                SText("+${change.added}", style = Mono.copy(color = p.addedText))
                SText("−${change.removed}", style = Mono.copy(color = p.removedText))
            }
            HorizontalDivider(thickness = 0.5.dp, color = p.hairline)
            val lines = @Composable {
                SelectionContainer {
                    Column(Modifier.horizontalScroll(rememberScrollState()).width(IntrinsicSize.Max).padding(vertical = Space.compact)) {
                        change.lines.forEach { line ->
                            val (background, color) = when (line.mark) {
                                '+' -> p.addedBackground to p.addedText
                                '−' -> p.removedBackground to p.removedText
                                '⋯' -> Color.Transparent to p.mutedText
                                else -> Color.Transparent to p.text
                            }
                            androidx.compose.material3.Text(
                                "${line.mark} ${line.text}",
                                Modifier.fillMaxWidth().background(background).padding(horizontal = 10.dp),
                                color = color,
                                style = Mono,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
            if (tall) lines() else Box(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) { lines() }
            if (change.more) SText("More lines changed than are shown. The rest is on your computer.", Modifier.padding(10.dp), style = Type.caption, tone = TextTone.Muted)
        }
    }
}

/** What a command printed, opened on its newest lines. */
@Composable
private fun Output(text: String) {
    val p = LocalPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp),
        shape = RoundedCornerShape(Radius.control),
        color = p.codeBackground,
        border = BorderStroke(0.5.dp, p.hairline),
    ) {
        SelectionContainer {
            Box(Modifier.verticalScroll(rememberEndScroll()).horizontalScroll(rememberScrollState())) {
                androidx.compose.material3.Text(text, Modifier.padding(10.dp), color = p.secondaryText, style = Mono, softWrap = false)
            }
        }
    }
}

@Composable
private fun Plan(items: List<PlanItem>) {
    val p = LocalPalette.current
    var open by rememberSaveable { mutableStateOf(true) }
    val done = items.count { it.done }
    Card(subtle = true) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Layout.control).clickable(role = Role.Button, onClickLabel = if (open) "Hide the plan" else "Show the plan") { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SText("Plan", Modifier.weight(1f).semantics { heading() }, style = Type.label)
            SText("$done of ${items.size} done", style = Type.caption, tone = TextTone.Secondary)
        }
        if (open) items.forEach { item ->
            Row(
                Modifier.semantics(mergeDescendants = true) { contentDescription = "${item.text}. ${item.state}" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                when {
                    item.done -> SIcon(SovraIcons.Check, null, tint = p.success, size = 16.dp)
                    item.doing -> CircularProgressIndicator(Modifier.size(14.dp), color = p.link, strokeWidth = 2.dp)
                    item.dropped -> SIcon(SovraIcons.Close, null, tint = p.mutedText, size = 16.dp)
                    else -> Box(Modifier.size(16.dp).padding(2.dp).border(1.5.dp, p.mutedText, RoundedCornerShape(Radius.pill)))
                }
                SText(item.text, Modifier.weight(1f), style = Type.caption, tone = if (item.done || item.dropped) TextTone.Secondary else TextTone.Primary)
            }
        }
    }
}

/** What the helper is doing right now, so a long step is never a silent spinner. */
@Composable
private fun Working(working: CodeWorking, compact: Boolean = false) {
    val p = LocalPalette.current
    Card(subtle = true) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            CircularProgressIndicator(Modifier.size(16.dp), color = p.ring, strokeWidth = 2.dp)
            SText(working.headline, Modifier.weight(1f), style = Type.label, maxLines = if (compact) 1 else 2)
            working.elapsed?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
        }
        if (!compact) working.details.forEach { SText(it, style = Type.caption, tone = TextTone.Secondary, maxLines = 2) }
    }
}

/** The step that waits for you, with pinned answers while details scroll. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Asking(step: CodeEntry.Step, busy: Boolean, limit: Dp, press: (UiElement) -> Unit, reply: (UiElement, String) -> Unit, collapsed: Boolean = false) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    val question = step.question
    var writing by remember(step.id) { mutableStateOf<UiElement?>(null) }
    var words by remember(step.id) { mutableStateOf("") }
    val density = LocalDensity.current
    var answersHeight by remember { mutableStateOf(Layout.control) }
    val inset = 14.dp
    val cramped = limit < answersHeight + inset * 2 + Space.small + Layout.control
    val cardScroll = rememberScrollState()
    val detailScroll = rememberScrollState()
    val send: () -> Unit = {
        val open = writing
        val text = words.trim()
        if (open != null && text.isNotEmpty()) {
            reply(open, text)
            writing = null
            words = ""
        }
    }
    Surface(
        modifier = Modifier
            .alpha(if (collapsed) 0f else 1f)
            .fillMaxWidth()
            .heightIn(max = limit)
            .then(if (collapsed) Modifier.clearAndSetSemantics {} else Modifier),
        shape = shape,
        color = p.warning.copy(alpha = if (p.dark) 0.14f else 0.10f),
    ) {
        Column(
            Modifier.then(if (cramped) Modifier.verticalScroll(cardScroll) else Modifier).padding(inset),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Column(
                if (cramped) Modifier else Modifier.weight(1f, fill = false).verticalScroll(detailScroll),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (question != null) {
                    SText(question.heading ?: "The helper has a question", Modifier.semantics { heading() }, style = Type.label, tone = TextTone.Warning)
                    SText(question.text)
                } else {
                    SText("The helper is waiting for your OK", Modifier.semantics { heading() }, style = Type.label, tone = TextTone.Warning)
                    SText(step.what, style = Mono)
                    step.note?.let { SText(it, style = Type.caption, tone = if (step.refused) TextTone.Danger else TextTone.Secondary) }
                    step.details?.let { toggle ->
                        SButton(toggle.label, { press(toggle.element) }, variant = ButtonVariant.Ghost, compact = true, enabled = !busy, says = toggle.element.label)
                    }
                    step.changes.forEach { ChangeView(it, tall = true) }
                    step.output?.takeIf { it.isNotBlank() && step.change == null }?.let { Output(it) }
                }
            }
            Column(
                Modifier.onSizeChanged { answersHeight = with(density) { it.height.toDp() } },
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) answers@{
                if (writing != null) {
                    SearchBox(
                        words, { words = it }, if (question != null) "Your answer" else "What should the helper do instead?",
                        onSearch = send, icon = SovraIcons.Chat, clearLabel = "Clear what you wrote",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        SButton("Send", send, variant = ButtonVariant.Primary, enabled = !busy && words.isNotBlank(), hint = "Send this to the helper")
                        SButton("Cancel", { writing = null; words = "" }, variant = ButtonVariant.Ghost)
                    }
                    return@answers
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    if (question != null) {
                        question.options.forEach { option -> SButton(option.label, { press(option.element) }, enabled = !busy, hint = "Answer: ${option.label}") }
                        question.sendAnswers?.let { all -> SButton("Send answers", { press(all) }, variant = ButtonVariant.Primary, enabled = !busy && all.disabled != true) }
                        question.own?.let { own -> SButton("Type your own answer", { writing = own }, variant = ButtonVariant.Ghost, enabled = !busy) }
                        question.skip?.let { skip -> SButton("Skip", { press(skip) }, variant = ButtonVariant.Ghost, enabled = !busy, hint = "Skip this question") }
                    } else {
                        step.answers.filter { it.label == "Allow" || it.label == "Decline" }.forEach { answer ->
                            val allow = answer.label == "Allow"
                            SButton(
                                if (allow) "Allow" else "Don’t allow", { press(answer.element) }, enabled = !busy,
                                variant = if (allow) ButtonVariant.Primary else ButtonVariant.Ghost,
                                hint = if (allow) "Allow this step once" else "Refuse this step",
                            )
                        }
                        step.moreChoices?.let { toggle ->
                            SButton(toggle.label.orEmpty(), { press(toggle) }, variant = ButtonVariant.Ghost, compact = true, enabled = !busy)
                        }
                        step.answers.filter { it.label == "Always allow" || it.label == "Allow all edits" }.forEach { answer ->
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                                SButton(answer.label, { press(answer.element) }, enabled = !busy)
                                SText(
                                    if (answer.label == "Always allow") "Allow this kind of step in this project without asking again."
                                    else "Let the helper change files without asking. It will still ask about commands.",
                                    style = Type.caption,
                                    tone = TextTone.Secondary,
                                )
                            }
                        }
                        step.instead?.let { instead ->
                            SButton("Tell it what to do instead", { writing = instead }, variant = ButtonVariant.Ghost, enabled = !busy, hint = "Decline, and say what the helper should do")
                        }
                    }
                }
            }
        }
    }
}

/** Floating tonal composer with mode picker, Undo/Redo, Attach/Attached chips, Run and Deploy. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageBox(
    draft: String,
    onDraft: (String) -> Unit,
    composer: CodeComposer?,
    run: CodeAnswer?,
    deploy: CodeAnswer?,
    live: Boolean,
    busy: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    press: (UiElement) -> Unit,
    pills: Boolean = true,
    reviewRequest: Boolean = false,
    onFocus: (Boolean) -> Unit = {},
) {
    val p = LocalPalette.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val hideKeyboard: () -> Unit = { focusManager.clearFocus(); keyboard?.hide() }
    var focused by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val mode = composer?.mode
    val modeButton = composer?.modeButton
    val toggleModes: () -> Unit = {
        val opening = !choosing
        choosing = opening
        val open = composer?.modes?.isNotEmpty() == true
        if (modeButton != null && opening != open) press(modeButton)
    }

    if (pills && choosing && composer != null) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SText("How much may the helper do without asking?", Modifier.weight(1f).semantics { heading() }, style = Type.label)
                IconAction(SovraIcons.Close, "Close the choices", toggleModes)
            }
            if (composer.modes.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = p.ring, strokeWidth = 2.dp)
                    SText("Getting the choices from your computer…", style = Type.caption, tone = TextTone.Secondary)
                }
            }
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                composer.modes.forEach { choice ->
                    val shape = RoundedCornerShape(Radius.control)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Layout.control)
                            .clip(shape)
                            .background(if (choice.chosen) p.selection else Color.Transparent)
                            .clickable(enabled = !busy, role = Role.RadioButton, onClickLabel = "Choose ${choice.label}") {
                                choosing = false
                                press(choice.element)
                            }
                            .padding(horizontal = 12.dp, vertical = Space.snug),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        Column(Modifier.weight(1f)) {
                            SText(choice.label, style = Type.label)
                            choice.meaning?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
                        }
                        if (choice.chosen) SIcon(SovraIcons.Check, "Chosen", tint = p.link, size = 18.dp)
                    }
                }
            }
        }
    }

    if (pills && composer?.attachments?.isNotEmpty() == true) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            composer.attachments.forEach { attachment ->
                val shape = RoundedCornerShape(Radius.pill)
                Row(
                    Modifier
                        .heightIn(min = Layout.control)
                        .clip(shape)
                        .background(p.selection)
                        .clickable(enabled = !busy && attachment.remove.disabled != true, role = Role.Button, onClickLabel = "Remove ${attachment.name}") {
                            press(attachment.remove)
                        }
                        .semantics(mergeDescendants = true) { contentDescription = "Attached: ${attachment.name}. Tap to remove" }
                        .padding(start = 12.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.snug),
                ) {
                    SIcon(SovraIcons.Document, null, tint = p.link, size = 15.dp)
                    SText(attachment.name, style = Type.caption.copy(fontWeight = FontWeight.Medium), tone = TextTone.Link, maxLines = 1)
                    SIcon(SovraIcons.Close, null, tint = p.secondaryText, size = 14.dp)
                }
            }
        }
    }

    if (pills) FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.snug), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        if (mode != null) Pill(SovraIcons.Lock, mode, "How much the helper may do: $mode. Change it", !busy, toggleModes)
        composer?.attach?.let { attach ->
            Pill(SovraIcons.Add, "Attach", "Attach pictures or files on your computer", !busy && attach.disabled != true) { press(attach) }
        }
        composer?.undo?.let { undo ->
            Pill(SovraIcons.Undo, "Undo", "Put every file the last request changed back the way it was", !busy && undo.disabled != true) { press(undo) }
        }
        composer?.redo?.let { redo ->
            Pill(SovraIcons.Refresh, "Redo", "Bring back what Go back took away", !busy && redo.disabled != true) { press(redo) }
        }
        run?.let { Pill(SovraIcons.Play, it.label, "${it.label} this project", !busy && it.element.disabled != true) { press(it.element) } }
        deploy?.let { Pill(SovraIcons.Chip, "Deploy", it.label, !busy && it.element.disabled != true) { press(it.element) } }
    }

    // The same message box as in Chat.
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.bubble))
            .background(p.composerBackground)
            .padding(Space.snug),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        Box(Modifier.weight(1f).heightIn(min = Layout.control).padding(start = 12.dp, top = 10.dp, bottom = 10.dp), contentAlignment = Alignment.CenterStart) {
            if (draft.isEmpty()) SText(
                if (composer?.working == true) "The helper is working. You can keep typing." else "Say what to build or change",
                tone = TextTone.Muted,
                maxLines = 1,
            )
            BasicTextField(
                draft,
                onDraft,
                Modifier.fillMaxWidth().heightIn(max = 140.dp).onFocusChanged {
                    focused = it.isFocused
                    onFocus(it.isFocused)
                }.semantics { contentDescription = "Request for the coding helper" },
                enabled = live && composer?.box != null,
                textStyle = Type.body.copy(color = p.text),
                cursorBrush = SolidColor(p.ring),
            )
        }
        if (focused && WindowInsets.isImeVisible) {
            if (reviewRequest) SButton("Review request", hideKeyboard, compact = true)
            else IconAction(SovraIcons.Keyboard, "Hide keyboard", hideKeyboard)
        }
        if (composer?.working == true) {
            IconAction(SovraIcons.Stop, "Stop the helper", onStop, enabled = live, background = p.stopBackground, tint = p.primaryForeground)
        } else {
            IconAction(
                SovraIcons.Send, "Send", onSend, enabled = canSend,
                background = if (canSend) p.sendReadyBackground else p.hover,
                tint = if (canSend) p.sendReadyForeground else p.mutedText,
            )
        }
    }
}

/** A small rounded tonal action above the message box. */
@Composable
private fun Pill(icon: ImageVector, label: String, hint: String, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.pill)
    Row(
        Modifier
            .heightIn(min = Layout.control)
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(p.surfaceContainerHigh)
            .border(0.5.dp, p.hairline, shape)
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = hint }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        SIcon(icon, null, tint = p.link, size = 15.dp)
        SText(label, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------
// Review changes pane
// ---------------------------------------------------------------------------------------

@Composable
private fun ReviewPane(
    store: RemoteStore,
    review: CodeReviewPanel?,
    available: Boolean,
    busy: Boolean,
    press: (UiElement) -> Unit,
    onOpenOnComputer: () -> Unit,
    onBack: () -> Unit,
) {
    val p = LocalPalette.current
    var baseQuery by rememberSaveable(review?.compareInput?.target) { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        PaneTitle("Review changes", "Back to the conversation", onBack, subtitle = review?.status)
        if (review == null) {
            if (!available) {
                Card(subtle = true) {
                    SText("Nothing to review yet", style = Type.label)
                    SText("Open a project with changes on your computer to compare and mark files reviewed here.", style = Type.caption, tone = TextTone.Secondary)
                }
            } else {
                Waiting("Opening Review changes on your computer…", spinning = true)
                SButton("Open Review changes", onOpenOnComputer, Modifier.fillMaxWidth(), enabled = !busy)
            }
            return@Column
        }

        review.compareInput?.let { input ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                SearchBox(
                    value = baseQuery,
                    onChange = { baseQuery = it },
                    placeholder = "Branch or commit (empty = last commit)",
                    modifier = Modifier.weight(1f),
                    icon = SovraIcons.Link,
                    clearLabel = "Clear compare target",
                    enabled = !busy && input.disabled != true,
                    onSearch = {
                        val query = baseQuery
                        store.launch { store.perform { fillCodeBox(it, input.ref(), query) } }
                    },
                )
                review.compareButton?.let { compare ->
                    SButton(
                        "Compare",
                        {
                            val query = baseQuery
                            store.launch {
                                if (query.isNotBlank()) store.perform { fillCodeBox(it, input.ref(), query) }
                                store.perform { pressInCode(it, compare.ref()) }
                            }
                        },
                        compact = true,
                        variant = ButtonVariant.Primary,
                        enabled = !busy && compare.disabled != true,
                    )
                }
            }
        }

        review.status?.let { status ->
            NoticeBanner(Tone.Info, status)
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (review.files.isEmpty()) {
                item {
                    SText("No changed files to review.", Modifier.padding(Space.small), tone = TextTone.Secondary)
                }
            }
            items(review.files, key = { it.mark.target }) { file ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(Radius.card),
                    color = p.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, p.hairline),
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                            SIcon(
                                if (file.reviewed) SovraIcons.Check else SovraIcons.Compose,
                                null,
                                tint = if (file.reviewed) p.success else p.warning,
                                size = 18.dp,
                            )
                            SText(file.path, Modifier.weight(1f), style = Mono, maxLines = 2)
                            SButton(
                                if (file.reviewed) "Reviewed" else "Mark reviewed",
                                { press(file.mark) },
                                compact = true,
                                pill = true,
                                variant = if (file.reviewed) ButtonVariant.Secondary else ButtonVariant.Primary,
                                enabled = !busy && file.mark.disabled != true,
                                says = if (file.reviewed) "Reviewed: ${file.path}" else "Mark reviewed: ${file.path}",
                            )
                        }
                        file.change?.let { ChangeView(it) }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// Live output pane ("Your project, running")
// ---------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveOutputPane(
    liveOutput: CodeLiveOutput?,
    seeRunning: CodeAnswer?,
    busy: Boolean,
    press: (UiElement) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        PaneTitle("Your project, running", "Back to the conversation", onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            if (liveOutput == null) {
                GroupedSection(header = "Live preview") {
                    Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        SText("No running preview detected right now.", style = Type.body, tone = TextTone.Secondary)
                        seeRunning?.let {
                            SText(it.label, style = Type.caption, tone = TextTone.Link)
                        }
                    }
                }
                NoticeBanner(
                    Tone.Info,
                    "Starting live servers and opening browser previews happens on your computer.",
                )
                return@Column
            }

            GroupedSection(header = liveOutput.heading ?: "Status") {
                Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    liveOutput.status?.let { SText(it, style = Type.body) }
                    val remoteButtons = liveOutput.buttons.filterNot { isComputerOnlyLiveButton(it.label) }
                    if (remoteButtons.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Space.small),
                            verticalArrangement = Arrangement.spacedBy(Space.small),
                        ) {
                            remoteButtons.forEach { button ->
                                SButton(
                                    button.label,
                                    { press(button.element) },
                                    compact = true,
                                    variant = ButtonVariant.Primary,
                                    enabled = !busy && button.element.disabled != true,
                                )
                            }
                        }
                    }
                }
            }

            if (liveOutput.computerOnlyButtons.isNotEmpty() || seeRunning != null) {
                GroupedSection(
                    header = "Available on your computer",
                    footer = "These actions open windows or browsers on your computer and cannot be started directly from the phone.",
                ) {
                    val names = (liveOutput.computerOnlyButtons.map { it.label } + listOfNotNull(seeRunning?.label)).distinct()
                    names.forEachIndexed { index, label ->
                        GroupedRow(
                            title = label,
                            icon = SovraIcons.Computer,
                            enabled = false,
                            showDivider = index < names.lastIndex,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// Read-only Terminal pane
// ---------------------------------------------------------------------------------------

@Composable
private fun TerminalPane(
    terminal: CodeTerminalPanel?,
    busy: Boolean,
    press: (UiElement) -> Unit,
    onBack: () -> Unit,
) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        PaneTitle("Terminal", "Back to the conversation", onBack, subtitle = "Read-only output")
        if (terminal == null) {
            Card(subtle = true) {
                SText("Terminal isn’t open on your computer", style = Type.label)
                SText("Open a terminal in this project on your computer to read its output here. Typing always happens on your computer.", style = Type.caption, tone = TextTone.Secondary)
            }
            return@Column
        }

        if (terminal.tabs.isNotEmpty() || terminal.openAnother != null) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.snug),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                terminal.tabs.forEach { tab ->
                    val shape = RoundedCornerShape(Radius.pill)
                    Box(
                        Modifier
                            .heightIn(min = Layout.control)
                            .clip(shape)
                            .background(if (tab.showing) p.selection else p.surfaceContainerHigh)
                            .clickable(enabled = !busy && !tab.showing, role = Role.Tab, onClickLabel = "Show terminal ${tab.number}") {
                                press(tab.element)
                            }
                            .semantics { selected = tab.showing }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        SText(
                            "Terminal ${tab.number}",
                            style = Type.caption.copy(fontWeight = if (tab.showing) FontWeight.SemiBold else FontWeight.Medium),
                            tone = if (tab.showing) TextTone.Link else TextTone.Secondary,
                        )
                    }
                }
                terminal.openAnother?.let { another ->
                    IconAction(SovraIcons.Add, "Open another terminal", { press(another) }, enabled = !busy && another.disabled != true)
                }
            }
        }

        if (terminal.showingEarlier) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(Radius.control),
                color = p.warning.copy(alpha = if (p.dark) 0.14f else 0.09f),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = Space.small),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    SText(
                        terminal.earlierStatus ?: "Showing earlier output.",
                        Modifier.weight(1f),
                        style = Type.caption,
                    )
                    terminal.backToNewest?.let { back ->
                        SButton(
                            "Back to newest",
                            { press(back) },
                            compact = true,
                            variant = ButtonVariant.Primary,
                            enabled = !busy && back.disabled != true,
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            shape = RoundedCornerShape(Radius.card),
            color = p.codeBackground,
            border = BorderStroke(0.5.dp, p.hairline),
        ) {
            SelectionContainer {
                val scroll = rememberEndScroll()
                Box(Modifier.fillMaxSize().verticalScroll(scroll).horizontalScroll(rememberScrollState())) {
                    androidx.compose.material3.Text(
                        terminal.output ?: "No terminal output yet.",
                        Modifier.padding(12.dp),
                        color = p.text,
                        style = Mono,
                        softWrap = false,
                    )
                }
            }
        }
        NoticeBanner(Tone.Info, "This terminal view is read-only. Type commands directly on your computer.")
    }
}

// ---------------------------------------------------------------------------------------
// Git branches, worktrees and history readout
// ---------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GitPane(
    store: RemoteStore,
    gitMap: CodeGitMap?,
    available: Boolean,
    busy: Boolean,
    press: (UiElement) -> Unit,
    onOpenOnComputer: () -> Unit,
    onBack: () -> Unit,
) {
    val p = LocalPalette.current
    var query by rememberSaveable(gitMap?.search?.target) { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        PaneTitle(
            title = if (gitMap?.reviewMode == true) "Review Git changes" else "Git branches & history",
            back = "Back to the conversation",
            onBack = onBack,
            trailing = {
                gitMap?.refresh?.let { refresh ->
                    IconAction(SovraIcons.Refresh, "Refresh Git branches and worktrees", { press(refresh) }, enabled = !busy && refresh.disabled != true)
                }
            },
        )
        if (gitMap == null) {
            if (!available) {
                Card(subtle = true) {
                    SText("Git history isn’t available for this screen", style = Type.label)
                    SText("Open a Git project on your computer to inspect branches, worktrees and history here.", style = Type.caption, tone = TextTone.Secondary)
                }
            } else {
                Waiting("Opening Git branches and history…", spinning = true)
                SButton("Open Git view", onOpenOnComputer, Modifier.fillMaxWidth(), enabled = !busy)
            }
            return@Column
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            if (gitMap.projectButtons.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.snug),
                    verticalArrangement = Arrangement.spacedBy(Space.compact),
                ) {
                    gitMap.projectButtons.forEach { proj ->
                        SButton(
                            proj.label,
                            { press(proj.element) },
                            compact = true,
                            pill = true,
                            enabled = !busy && proj.element.disabled != true,
                        )
                    }
                }
            }

            gitMap.search?.let { box ->
                SearchBox(
                    value = query,
                    onChange = { query = it },
                    placeholder = "Find a branch, folder, session or commit",
                    enabled = !busy && box.disabled != true,
                    onSearch = {
                        val text = query
                        store.launch { store.perform { fillCodeBox(it, box.ref(), text) } }
                    },
                )
            }

            if (gitMap.filters.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Space.snug),
                ) {
                    gitMap.filters.forEach { filter ->
                        val shape = RoundedCornerShape(Radius.pill)
                        Box(
                            Modifier
                                .heightIn(min = Layout.control)
                                .clip(shape)
                                .background(if (filter.chosen) p.selection else p.surfaceContainerHigh)
                                .clickable(enabled = !busy && filter.element.disabled != true, role = Role.Tab, onClickLabel = filter.label) {
                                    press(filter.element)
                                }
                                .semantics { selected = filter.chosen }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            SText(
                                filter.label,
                                style = Type.caption.copy(fontWeight = if (filter.chosen) FontWeight.SemiBold else FontWeight.Medium),
                                tone = if (filter.chosen) TextTone.Link else TextTone.Secondary,
                            )
                        }
                    }
                }
            }

            gitMap.status?.let { status ->
                NoticeBanner(Tone.Info, status)
            }

            if (gitMap.reviewPull != null || gitMap.reviewMerges.isNotEmpty()) {
                GroupedSection(header = "Actions") {
                    gitMap.reviewPull?.let { pull ->
                        GroupedRow(
                            title = "Review pull",
                            icon = SovraIcons.Refresh,
                            chevron = true,
                            enabled = !busy && pull.disabled != true,
                            showDivider = gitMap.reviewMerges.isNotEmpty(),
                        ) { press(pull) }
                    }
                    gitMap.reviewMerges.forEachIndexed { index, merge ->
                        GroupedRow(
                            title = merge.label,
                            icon = SovraIcons.Link,
                            chevron = true,
                            enabled = !busy && merge.element.disabled != true,
                            showDivider = index < gitMap.reviewMerges.lastIndex,
                        ) { press(merge.element) }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// Starting: a request waiting for its project, or nothing open yet
// ---------------------------------------------------------------------------------------

@Composable
private fun Start(store: RemoteStore, start: CodeStart, busy: Boolean, press: (UiElement) -> Unit, onProjects: () -> Unit) {
    var folder by rememberSaveable { mutableStateOf("") }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var filled by rememberSaveable { mutableStateOf<String?>(null) }
    val saving = start.sends && start.folder != null
    LaunchedEffect(start.review?.folder) {
        start.review?.let { folder = it.folder; browsing = false }
    }
    LaunchedEffect(start.suggested, saving) {
        val offered = start.suggested.takeIf { saving }
        if (offered != null && (folder.isBlank() || folder == filled)) {
            folder = offered
            filled = offered
        }
    }
    if (browsing && start.review == null) return FolderPicker(store, live = !busy, madeLater = true, onClose = { browsing = false }) {
        folder = it.path
        filled = null
        browsing = false
        null
    }
    val open: () -> Unit = {
        val path = folder
        if (path.isNotBlank()) store.launch {
            store.perform { openCodeFolder(it, path) }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.compact), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        SText(
            when {
                saving -> "Where should this be saved?"
                start.request != null -> "Where should the helper build this?"
                else -> "What do you want to build?"
            },
            Modifier.semantics { heading() },
            style = Type.pageTitle,
        )
        start.request?.let { request ->
            Card(Modifier.fillMaxWidth()) {
                SText("Your request", style = Type.caption, tone = TextTone.Secondary)
                SText(request)
                SText(
                    if (start.sends) "The helper starts on it as soon as you choose." else "Open a project and it will be waiting in the message box.",
                    style = Type.caption,
                    tone = TextTone.Secondary,
                )
            }
        }
        start.review?.let { review ->
            fun answer(button: UiElement) {
                store.launch { store.perform { pressInCode(it, button.ref(), review) } }
            }
            Card {
                SText("This folder doesn’t exist. Create it?", style = Type.label)
                SText(review.folder)
                SButton("Create the folder", { answer(review.create) }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary, enabled = !busy && review.create.disabled != true)
                SButton("Cancel", { answer(review.cancel) }, Modifier.fillMaxWidth(), enabled = !busy && review.cancel.disabled != true)
            }
            return@Column
        }
        if (saving) {
            Card {
                SText("Folder for the new project", style = Type.label)
                SText(
                    "Your new project gets a folder of its own on your computer. Keep this one or choose another place. Nothing is made until you start.",
                    style = Type.caption,
                    tone = TextTone.Secondary,
                )
                SearchBox(folder, { folder = it }, "~/Projects/my-app", onSearch = open, icon = SovraIcons.Folder, clearLabel = "Clear the folder")
                SButton("Choose another folder…", { browsing = true }, Modifier.fillMaxWidth(), enabled = !busy)
                if (folder.isNotBlank()) SText("It will be saved in ${folder.trim()}", style = Type.caption, tone = TextTone.Secondary)
                SButton("Start here", open, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary, enabled = !busy && folder.isNotBlank())
            }
            start.keepWorking?.let { keep ->
                SButton(keep.label, { press(keep.element) }, Modifier.fillMaxWidth(), enabled = !busy)
            }
            SButton("Choose one of your projects", onProjects, Modifier.fillMaxWidth(), enabled = !busy)
            return@Column
        }
        start.keepWorking?.let { keep ->
            SButton(keep.label, { press(keep.element) }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary, enabled = !busy)
        }
        SButton(
            if (start.request != null) "Choose another project" else "Choose one of your projects",
            onProjects,
            Modifier.fillMaxWidth(),
            variant = if (start.keepWorking == null) ButtonVariant.Primary else ButtonVariant.Secondary,
            enabled = !busy,
        )
        if (start.folder != null) {
            Card(subtle = true) {
                SText("Or start in a folder", style = Type.label)
                SButton("Choose a folder…", { browsing = true }, Modifier.fillMaxWidth(), enabled = !busy)
                SText("Browse your computer or type a folder path. Check the location before opening it.", style = Type.caption, tone = TextTone.Secondary)
                SearchBox(folder, { folder = it }, "~/Projects/my-app", onSearch = open, icon = SovraIcons.Folder, clearLabel = "Clear the folder")
                SButton("Open this folder", open, Modifier.fillMaxWidth(), enabled = !busy && folder.isNotBlank())
            }
        }
        if (start.request == null) SText("Then tell the helper what you want, and it writes the code on your computer.", tone = TextTone.Secondary)
    }
}

// ---------------------------------------------------------------------------------------
// Projects
// ---------------------------------------------------------------------------------------

@Composable
private fun Projects(
    store: RemoteStore,
    projects: CodeProjects?,
    current: String?,
    busy: Boolean,
    press: (UiElement) -> Unit,
    currentFolder: String?,
    starting: CodeStart?,
    onProjectAgents: ((String) -> Unit)?,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val p = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var confirmingRemove by remember { mutableStateOf<CodeProjectEntry?>(null) }
    val state by store.agents.state.collectAsState()
    val board = state.board
    val modern = projects?.separateProjects == true && board != null && onProjectAgents != null
    if (browsing && onProjectAgents != null) return FolderPicker(store, live = !busy, madeLater = false, onClose = { browsing = false }) { chosen ->
        when (val result = store.ask(AgentRequest.OpenProject(chosen.folder.path, chosen.newFolder))) {
            is Outcome.Failed -> result.message
            is Outcome.Ok -> {
                browsing = false
                onProjectAgents(chosen.path)
                null
            }
        }
    }

    confirmingRemove?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmingRemove = null },
            containerColor = p.surface,
            title = { SText("Remove ${entry.name}?", style = Type.sectionTitle) },
            text = { SText("It leaves your projects list on the computer. Files on disk stay safe.") },
            dismissButton = { SButton("Cancel", { confirmingRemove = null }, variant = ButtonVariant.Ghost) },
            confirmButton = {
                SButton(
                    "Remove",
                    {
                        confirmingRemove = null
                        entry.remove?.let(press)
                    },
                    variant = ButtonVariant.Danger,
                )
            },
        )
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        PaneTitle("Your projects", "Back to the conversation", onBack, subtitle = current?.let { "Open now: $it" })
        if (projects == null) {
            Waiting("Getting your projects from your computer…", spinning = true)
            return@Column
        }
        if (projects.projectEntries.isNotEmpty()) {
            projects.search?.let { box ->
                SearchBox(query, { query = it }, "Find a project", onSearch = {
                    val words = query
                    store.launch { store.perform { fillCodeBox(it, box.ref(), words) } }
                })
            }
            val visibleEntries = projects.projectEntries.filter {
                query.isBlank() || it.name.contains(query, ignoreCase = true) || (it.summary?.contains(query, ignoreCase = true) == true)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                itemsIndexed(visibleEntries, key = { _, entry -> entry.element.target }) { index, entry ->
                    val savedText = if (entry.savedCount > 0) "${entry.savedCount} saved" else null
                    val subtitle = listOfNotNull(entry.summary, savedText).distinct().joinToString(" · ").ifEmpty { null }
                    GroupedRow(
                        title = entry.name,
                        subtitle = subtitle,
                        icon = SovraIcons.Folder,
                        badge = if (entry.needsYou) "Needs you" else savedText,
                        selected = entry.showing,
                        enabled = !busy,
                        position = groupPosition(index, visibleEntries.size),
                        showDivider = index < visibleEntries.lastIndex,
                        trailing = entry.remove?.let {
                            {
                                IconAction(
                                    SovraIcons.Close,
                                    "Remove ${entry.name} from the projects list",
                                    { confirmingRemove = entry },
                                    enabled = !busy,
                                )
                            }
                        },
                    ) {
                        press(entry.element)
                        onBack()
                    }
                }
                projects.showAllProjects?.let { showAll ->
                    item(key = "show-all") {
                        val moreLabel = projects.moreProjectsCount?.let { "Show all projects ($it more)" } ?: "Show all projects"
                        SButton(moreLabel, { press(showAll) }, Modifier.fillMaxWidth().padding(top = Space.small), variant = ButtonVariant.Ghost, enabled = !busy)
                    }
                }
                projects.showFewerProjects?.let { showFewer ->
                    item(key = "show-fewer") {
                        SButton("Show fewer projects", { press(showFewer) }, Modifier.fillMaxWidth().padding(top = Space.small), variant = ButtonVariant.Ghost, enabled = !busy)
                    }
                }
            }
            projects.startNew?.let { fresh ->
                SButton("New project", { onBack(); press(fresh) }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary, enabled = !busy)
            }
            return@Column
        }

        if (modern) {
            val folders = board.projects.filter { it.name.contains(query, true) || it.folder.contains(query, true) }
            if (board.projects.size > 5 || query.isNotEmpty()) SearchBox(query, { query = it }, "Find a project")
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                if (folders.isEmpty()) item {
                    SText(if (query.isNotEmpty()) "No matching projects" else "No projects yet", tone = TextTone.Secondary)
                }
                items(folders, key = { it.folder }) { project ->
                    val count = board.agentsIn(project.folder).size
                    ProjectOption(project.name, "${project.folder} · ${sessionCount(count)}", project.folder == currentFolder) {
                        onProjectAgents(project.folder)
                    }
                }
                if (starting?.request != null && projects.rows.isNotEmpty()) {
                    item { SText("Continue a session", style = Type.label) }
                    itemsIndexed(projects.rows.filter { it.title.contains(query, true) }, key = { _, row -> row.element.target }) { index, row ->
                        val filtered = projects.rows.filter { it.title.contains(query, true) }
                        GroupedRow(
                            title = row.title,
                            icon = SovraIcons.Sessions,
                            enabled = !busy,
                            chevron = true,
                            position = groupPosition(index, filtered.size),
                            showDivider = index < filtered.lastIndex,
                        ) { onOpen(row.title) }
                    }
                }
            }
            SButton("New project", { if (starting?.request != null) onBack() else browsing = true }, Modifier.fillMaxWidth(), enabled = !busy)
            return@Column
        }

        projects.search?.let { box ->
            SearchBox(query, { query = it }, "Find a project", onSearch = {
                val words = query
                store.launch { store.perform { fillCodeBox(it, box.ref(), words) } }
            })
        }
        val recent = projects.recent
        val archived = projects.archived
        if (recent != null && archived != null) {
            Segmented(listOf("Recent", "Archived"), if (archived.chosen) 1 else 0, { index -> press(if (index == 0) recent.element else archived.element) })
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            if (projects.rows.isEmpty()) item {
                SText(if (archived?.chosen == true) "No archived projects." else "No projects yet. Start one in a folder from the Start page.", Modifier.padding(Space.small), tone = TextTone.Secondary)
            }
            itemsIndexed(projects.rows, key = { _, row -> row.element.target }) { index, row ->
                GroupedRow(
                    title = row.title,
                    subtitle = when {
                        row.archived -> "Archived. Tap to bring it back"
                        row.working -> "The helper is working here"
                        row.open -> "Open now"
                        else -> null
                    },
                    icon = SovraIcons.Folder,
                    enabled = !busy,
                    selected = row.open,
                    chevron = true,
                    position = groupPosition(index, projects.rows.size),
                    showDivider = index < projects.rows.lastIndex,
                    hint = if (row.archived) "Restore ${row.title}" else "Open ${row.title}",
                ) { onOpen(row.title) }
            }
        }
        projects.startNew?.let { fresh ->
            SButton("New project", { onBack(); press(fresh) }, Modifier.fillMaxWidth(), enabled = !busy, hint = "Open another folder")
        }
    }
}

// ---------------------------------------------------------------------------------------
// Files and the open file
// ---------------------------------------------------------------------------------------

@Composable
private fun Files(
    store: RemoteStore,
    files: CodeFiles?,
    project: String?,
    busy: Boolean,
    press: (UiElement) -> Unit,
    onBack: () -> Unit,
    onOpen: (UiElement) -> Unit,
) {
    val p = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        PaneTitle("Files", "Back to the conversation", onBack, subtitle = project)
        if (files == null) {
            Waiting("Getting the files from your computer…", spinning = true)
            return@Column
        }
        files.search?.let { box ->
            SearchBox(query, { query = it }, "Find a file by name", onSearch = {
                val words = query
                store.launch { store.perform { fillCodeBox(it, box.ref(), words) } }
            })
        }
        files.problem?.let { SText(it, style = Type.caption, tone = TextTone.Danger) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
            files.changed?.let { changed ->
                item(key = "changed") {
                    GroupedRow(
                        title = changed.label,
                        subtitle = if (changed.chosen) "Tap a file to see what changed" else "Tap to list them",
                        enabled = !busy,
                        icon = SovraIcons.Compose,
                        position = GroupPosition.Single,
                        showDivider = false,
                    ) { press(changed.element) }
                }
                items(files.changes, key = { "change-${it.element.target}" }) { change ->
                    FileRow(change.label, SovraIcons.Compose, 1, p.warning, !busy, "See the change to ${change.label}") { onOpen(change.element) }
                }
                item(key = "changed-end") { HorizontalDivider(Modifier.padding(vertical = Space.small), thickness = 0.5.dp, color = p.hairline) }
            }
            if (files.rows.isEmpty()) item { SText("Nothing here yet.", Modifier.padding(Space.small), tone = TextTone.Secondary) }
            items(files.rows, key = { it.element.target }) { row ->
                FileRow(
                    row.name, if (row.folder) SovraIcons.Folder else SovraIcons.Document, row.depth, if (row.open) p.link else p.text, !busy,
                    if (row.folder) "Open or close the folder ${row.name}" else "Read ${row.name}",
                ) { if (row.folder) press(row.element) else onOpen(row.element) }
            }
        }
    }
}

@Composable
private fun FileRow(name: String, icon: ImageVector, depth: Int, color: Color, enabled: Boolean, hint: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control)
            .clip(RoundedCornerShape(Radius.control))
            .alpha(if (enabled) 1f else 0.6f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick)
            .padding(start = Space.small + Space.medium * depth, end = Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SIcon(icon, null, tint = LocalPalette.current.secondaryText, size = 18.dp)
        SText(name, Modifier.weight(1f), style = Type.body.copy(color = color), maxLines = 1)
    }
}

@Composable
private fun Viewer(viewer: CodeViewer?, busy: Boolean, press: (UiElement) -> Unit, onBack: () -> Unit) {
    val open = viewer?.tabs?.firstOrNull { it.chosen }?.label ?: viewer?.document?.path?.substringAfterLast('/') ?: viewer?.change?.path?.substringAfterLast('/')
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        PaneTitle(open ?: "File", "Back to the files", onBack, subtitle = viewer?.document?.path ?: viewer?.change?.path)
        if (viewer == null || viewer.empty) {
            Waiting(if (viewer == null) "Opening the file on your computer…" else "Choose a file to read it here.", spinning = viewer == null)
            return@Column
        }
        if (viewer.tabs.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                viewer.tabs.forEach { tab ->
                    SButton(tab.label, { if (!tab.chosen) press(tab.element) }, compact = true, pill = true, variant = if (tab.chosen) ButtonVariant.Secondary else ButtonVariant.Ghost, enabled = !busy, hint = "Show ${tab.label}")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            viewer.switchBody?.let { to -> SButton(if (to.label == "File") "Show the whole file" else "Show what changed", { press(to.element) }, compact = true, enabled = !busy) }
            viewer.switchSource?.let { to -> SButton("Show as ${to.label.lowercase()}", { press(to.element) }, compact = true, variant = ButtonVariant.Ghost, enabled = !busy) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            val change = viewer.change
            val document = viewer.document
            when {
                change != null -> ChangeView(change, tall = true)
                document != null -> Document(document)
                else -> SText("${viewer.drawing}. Pictures show on your computer; choose “Show as source” to read the text behind it.", tone = TextTone.Secondary)
            }
        }
    }
}

@Composable
private fun Document(document: CodeDocument) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (!document.more && document.path.substringAfterLast('.').lowercase() in setOf("html", "htm")) {
            OpenWebsite(document.text)
        }
        if (document.path.lowercase().endsWith(".md")) Markdown(document.text) else SelectionContainer {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(Radius.control),
                color = p.codeBackground,
                border = BorderStroke(0.5.dp, p.hairline),
            ) {
                Box(Modifier.horizontalScroll(rememberScrollState())) {
                    androidx.compose.material3.Text(document.text, Modifier.padding(12.dp), color = p.text, style = Mono, softWrap = false)
                }
            }
        }
        if (document.more) SText("This is the start of a long file. The rest is on your computer.", style = Type.caption, tone = TextTone.Muted)
    }
}
