/*
 * The Code tab: Sovra's coding helper, working in a project on the computer.
 *
 * One line at the top names the project. Under it is the conversation: what you asked,
 * what the helper wrote, and each step it took with the change or output behind it. A
 * step that needs a yes, or a question, is pinned above the message box so it is never
 * missed. Files, what a file holds, and the project's settings are one tap away and come
 * back to the conversation with Back. Everything is read from what Sovra shows and done
 * by pressing Sovra's own controls.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.agentsIn
import ai.sovra.remote.protocol.folderOf
import ai.sovra.remote.protocol.SavedOutput
import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.CodeChange
import ai.sovra.remote.protocol.CodeComposer
import ai.sovra.remote.protocol.CodeConversation
import ai.sovra.remote.protocol.CodeDocument
import ai.sovra.remote.protocol.CodeEntry
import ai.sovra.remote.protocol.CodeFiles
import ai.sovra.remote.protocol.CodeProjects
import ai.sovra.remote.protocol.CodeScreen
import ai.sovra.remote.protocol.CodeStart
import ai.sovra.remote.protocol.CodeViewer
import ai.sovra.remote.protocol.CodeWorking
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.Intent
import ai.sovra.remote.protocol.PlanItem
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.codeModelChoices
import ai.sovra.remote.protocol.codeMore
import ai.sovra.remote.protocol.codeScreen
import ai.sovra.remote.protocol.fillCodeBox
import ai.sovra.remote.protocol.openCodeFolder
import ai.sovra.remote.protocol.openCodePage
import ai.sovra.remote.protocol.openCodeProject
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.replyInCode
import ai.sovra.remote.protocol.showCodeConversation
import ai.sovra.remote.protocol.showCodeFiles
import ai.sovra.remote.protocol.showCodeProjects
import ai.sovra.remote.protocol.stopCode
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
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ai.sovra.remote.protocol.GOAL_CHOICE
import ai.sovra.remote.protocol.GoalState
import ai.sovra.remote.protocol.CodeGoalChoice
import ai.sovra.remote.protocol.CodeGoal

/** Which part of Code the phone is showing. The conversation is home. */
enum class CodePane { Talk, Projects, Files, File, More }

private data class Sent(val text: String, /** `updatedAt` when sending finished. */ val doneAt: Long?)

private val Mono get() = Type.caption.copy(fontFamily = FontFamily.Monospace)

/** Below this much height for the conversation, the pinned card and the box come first. */
private val SHORT = 420.dp

/** What the message box needs under a pinned card when height is short. */
private val BOX_ROOM = 76.dp

@Composable
fun CodePanel(
    store: RemoteStore,
    snapshot: InspectResult,
    live: Boolean,
    onScroll: (UiElement, Int) -> Unit,
    /** Test and gallery hook: which part opens first. */
    startPane: CodePane = CodePane.Talk,
    /** Which agent the open conversation belongs to ("Agent 2 · Fix login · Claude"), when the computer's list holds it. */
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
    // Once per visit, so a failure is reported instead of retried in a loop.
    var opened by remember { mutableStateOf(false) }
    // A pull re-reads saved files even when the conversation did not change.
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
        PullToUpdate(onUpdate = { store.pullScreen() }, Modifier.fillMaxSize()) {
            Waiting(
                if (opened && !state.working) "Code did not open on your computer. Make sure Sovra’s main window is open there." else "Opening Code on your computer…",
                spinning = !opened || state.working,
            )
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
            CodePane.More -> if (code.more == null) code.bar.more?.let { more -> store.act(Intent.Click(more.ref())) }
        }
    }
    // Leaving the settings closes them on the computer too, so they never cover the conversation.
    val leaveMore: () -> Unit = {
        pane = CodePane.Talk
        if (code.more != null) code.bar.more?.let(press)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val showProjectBar = maxHeight >= Layout.control * 4
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            // Keep the draft and Stop reachable when a landscape keyboard fills most of the pane.
            if (showProjectBar && pane == CodePane.Talk && (code.conversation != null || code.start == null)) {
                ProjectBar(
                    project = currentAgent?.project?.ifBlank { null } ?: code.bar.project,
                    canBrowse = code.bar.files != null,
                    canSet = code.bar.more != null,
                    disabled = busy,
                    onProjects = { pane = CodePane.Projects },
                    onFiles = { pane = CodePane.Files },
                    onMore = { pane = CodePane.More },
                )
            }
            // With several agents going, the conversation says whose it is, even when the keyboard hides the project.
            if (agent != null && pane == CodePane.Talk && code.conversation != null) {
                Row(Modifier.semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                    SIcon(SovraIcons.Team, null, tint = LocalPalette.current.link, size = 16.dp)
                    SText(agent, Modifier.weight(1f), style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
                }
            }
            code.busy?.let { doing ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = LocalPalette.current.ring, strokeWidth = 2.dp)
                    SText(doing, style = Type.caption, tone = TextTone.Secondary)
                }
            }
            code.problem?.let { problem ->
                Card {
                    SText(problem, tone = TextTone.Danger)
                    code.retry?.let { retry -> SButton("Try again", { press(retry) }, compact = true, enabled = !busy) }
                }
            }
            PullToUpdate(
                onUpdate = {
                    store.pullScreen()
                    outputReload += 1
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                when (pane) {
                    CodePane.Talk -> ProjectOutputs(store, snapshot.codeSession, live && code.conversation?.working == null && code.conversation?.waiting == null, code.conversation?.entries?.size,
                        livePreview = code.conversation?.entries?.asReversed()?.takeWhile { it !is CodeEntry.Request }
                            ?.filterIsInstance<CodeEntry.Note>()?.firstOrNull { live && it.text.startsWith("Visual preview · step ") }?.text,
                        externalReload = outputReload) { previews ->
                        Talk(store, code, busy, live, press, snapshot.codeSession, previews, onProjects = { pane = CodePane.Projects })
                    }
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
                        // A computer with no file open has no viewer at all: once one was read
                        // here and is gone, go back to the files rather than wait for it.
                        var read by remember { mutableStateOf(false) }
                        LaunchedEffect(code.viewer == null) {
                            if (code.viewer != null) read = true else if (read) pane = CodePane.Files
                        }
                        Viewer(code.viewer, busy, press, onBack = { pane = CodePane.Files })
                    }
                    CodePane.More -> {
                        val group = code.more
                        // If the settings close on the computer while they show here (someone
                        // closed them there), go back to the conversation rather than wait for
                        // them forever.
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

/** The project that is open, and the ways to its files and settings. */
@Composable
private fun ProjectBar(project: String?, canBrowse: Boolean, canSet: Boolean, disabled: Boolean, onProjects: () -> Unit, onFiles: () -> Unit, onMore: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = Layout.control)
                .clip(shape)
                .background(p.surface)
                .border(1.dp, p.border, shape)
                .clickable(enabled = !disabled, role = Role.Button, onClickLabel = "Choose a project", onClick = onProjects)
                .semantics(mergeDescendants = true) { contentDescription = if (project != null) "Project $project. Choose another project" else "Choose a project" }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SIcon(SovraIcons.Folder, null, tint = p.link, size = 20.dp)
            SText(project ?: "Choose a project", Modifier.weight(1f), style = Type.label, maxLines = 1)
            SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 16.dp)
        }
        if (canBrowse) IconAction(SovraIcons.Document, "Files in this project", onFiles, enabled = !disabled)
        if (canSet) IconAction(SovraIcons.Settings, "More: name, model, how much it thinks and asks, and saving your work", onMore, enabled = !disabled)
    }
}

/** A title with a way back, for the parts that open over the conversation. */
@Composable
private fun PaneTitle(title: String, back: String, onBack: () -> Unit, subtitle: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
        IconAction(SovraIcons.Back, back, onBack)
        Column(Modifier.weight(1f)) {
            SText(title, Modifier.semantics { heading() }, style = Type.sectionTitle, maxLines = 1)
            subtitle?.let { SText(it, style = Type.caption, tone = TextTone.Secondary, maxLines = 1) }
        }
    }
}

// ---------------------------------------------------------------------------------------
// The conversation
// ---------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Talk(store: RemoteStore, code: CodeScreen, busy: Boolean, live: Boolean, press: (UiElement) -> Unit, session: String?, previews: List<SavedOutput>, onProjects: () -> Unit) {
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

    // The sent request stays until the computer shows a newer view.
    LaunchedEffect(state.updatedAt, sent) {
        val done = sent?.doneAt ?: return@LaunchedEffect
        if (state.updatedAt > done) sent = null
    }

    if (talk == null) {
        val start = code.start
        if (start != null) Start(store, start, busy, press, onProjects)
        else Elsewhere(
            // Someone at the computer opened its projects, files or a file over the conversation.
            what = when {
                code.overview != null -> "Your computer is showing your agents."
                code.projects != null -> "Your computer is showing your projects."
                code.viewer != null -> "Your computer is showing a file."
                code.files != null -> "Your computer is showing this project’s files."
                else -> "Your computer is showing another part of Code."
            },
            busy = busy,
            action = if (code.overview != null && code.bar.agents == null) "Choose a project" else "Show the conversation",
            onReturn = {
                // A narrow Sovra window has no way back from its agents but choosing a project.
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
                // Nothing was lost: put the words back so they can be sent again.
                sent = null
                draft = text
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // With little height (a phone on its side) what is pinned may take all of it but the
        // message box, and the pills step aside: Stop and the box must stay on screen.
        val short = maxHeight < SHORT
        val waiting = talk.waiting
        val pinned = waiting != null || talk.working != null
        val room = (maxHeight - composerHeight - Space.small * 2).coerceAtLeast(0.dp)
        val split = pinned && maxWidth >= 740.dp * density.fontScale
        val limit = if (split) room else minOf(if (short) room else maxHeight * 0.55f, room, 380.dp)
        val reviewInComposer = composerFocused && waiting != null && limit < Layout.control
        val tight = room < Layout.control
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (tight) 0.dp else Space.small)) {
            CodePanes(Modifier.weight(1f).fillMaxWidth().alpha(if (tight) 0f else 1f)
                .then(if (tight) Modifier.clearAndSetSemantics {} else Modifier), pinned, split, conversation = {
                if (talk.entries.isEmpty() && sent == null && talk.working == null && talk.plan.isEmpty()) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.small),
                        verticalArrangement = Arrangement.spacedBy(Space.small, Alignment.CenterVertically),
                    ) {
                        SText("What should the helper do?", Modifier.semantics { heading() }, style = Type.pageTitle)
                        SText("Say what to build or change in ${code.bar.project ?: "this project"}. The helper works on your computer and shows each step here.", tone = TextTone.Secondary)
                    }
                } else {
                    Conversation(talk, sent, code.partial, busy || talk.working != null, press, store, session, previews)
                }
            }) {
                // What waits for you, or what the helper is doing now, is pinned here whatever the
                // conversation is scrolled to.
                if (waiting != null) {
                    Asking(waiting, busy, if (reviewInComposer) 0.dp else limit,
                        press = { button -> store.launch { store.perform { pressInCode(it, button.ref(), waiting) } } },
                        reply = { open, words -> store.launch { store.perform { replyInCode(it, open.ref(), words, waiting) } } },
                        collapsed = reviewInComposer)
                } else {
                    if (!tight) talk.working?.let { Working(it, compact = short) }
                }
            }
            Column(
                Modifier.onSizeChanged { composerHeight = with(density) { it.height.toDp() } },
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                // The agent's goal, or Sovra's question about new goal words, sits above the box.
                if (!reviewInComposer && !tight) {
                    val enabled = live && !busy
                    code.goalChoice?.let { GoalChoiceCard(it, enabled, press) } ?: code.goalCard?.let { GoalCard(it, enabled, press) }
                }
                MessageBox(
                    draft = draft, onDraft = { draft = it }, composer = composer, run = code.bar.run, deploy = code.bar.deploy,
                    live = live, busy = busy, canSend = live && !state.working && sent == null && draft.isNotBlank() && composer?.box != null,
                    onSend = ::send, onStop = { store.launch { store.perform { stopCode(it) } } }, press = press,
                    pills = !(short && pinned),
                    reviewRequest = reviewInComposer, onFocus = { composerFocused = it },
                )
            }

        }
    }
}

/** The goal the agent works toward, with what its state allows. Each button presses the computer's own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalCard(goal: CodeGoal, enabled: Boolean, press: (UiElement) -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    val tint = when (goal.state) {
        GoalState.Active -> p.link
        GoalState.Paused -> p.warning
        GoalState.Met -> p.success
    }
    Column(
        Modifier.fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.border, shape).padding(Space.small),
        verticalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
            SIcon(SovraIcons.Check, null, tint = tint, size = 14.dp)
            SText(goal.status, Modifier.weight(1f), style = Type.caption, maxLines = 3)
        }
        if (goal.pause != null || goal.resume != null || goal.clear != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                goal.pause?.let { SButton("Pause", { press(it) }, compact = true, enabled = enabled, hint = "It stops working toward the goal until you resume it", says = "Pause goal") }
                goal.resume?.let { SButton("Resume", { press(it) }, variant = ButtonVariant.Primary, compact = true, enabled = enabled, hint = "It carries on toward the goal", says = "Resume goal") }
                goal.clear?.let { SButton("Clear", { press(it) }, variant = ButtonVariant.Ghost, compact = true, enabled = enabled, hint = "It no longer works toward this goal. What it has done stays", says = "Clear goal") }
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
            choice.separate?.let { SButton("Start it as a separate goal", { press(it) }, compact = true, enabled = enabled, hint = "A new agent on this project works on it now; this one keeps its goal") }
            choice.cancel?.let { SButton("Cancel", { press(it) }, variant = ButtonVariant.Ghost, compact = true, enabled = enabled, hint = "Keeps the words in the box on your computer", says = "Cancel and keep the words in the box") }
        }
    }
}

@Composable
private fun Conversation(talk: CodeConversation, sent: Sent?, partial: Boolean, busy: Boolean, press: (UiElement) -> Unit, store: RemoteStore, session: String?, previews: List<SavedOutput>) {
    val list = rememberLazyListState()
    // Open on the latest, then follow it while the reader stays at the end: someone who
    // scrolled up to read a change is left where they are.
    val follow = rememberFollowEnd(list, session)
    // Your own request is always shown, wherever you were reading.
    LaunchedEffect(sent != null) { if (sent != null) follow.resume() }
    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize().nestedScroll(follow)) {
        if (partial) item(key = "partial") {
            SText("This conversation is very long. Its oldest parts are on your computer.", style = Type.caption, tone = TextTone.Muted)
        }
        items(talk.entries, key = { it.id }) { entry ->
            when (entry) {
                is CodeEntry.Request -> RequestBubble(entry.text, rewind = entry.rewind?.takeIf { !busy }?.let { button -> { press(button) } })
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
private fun RequestBubble(text: String, sending: Boolean = false, rewind: (() -> Unit)? = null) {
    val p = LocalPalette.current
    var asking by remember { mutableStateOf(false) }
    if (asking && rewind != null) {
        // Going back puts files back on the computer: asked once more, in plain words.
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Go back to before this request?") },
            text = { Text("The files and the conversation are put back as they were before “$text”.") },
            confirmButton = { TextButton({ asking = false; rewind() }) { Text("Go back", color = p.danger) } },
            dismissButton = { TextButton({ asking = false }) { Text("Cancel") } },
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        val room = maxWidth
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
        if (rewind != null) IconAction(SovraIcons.Undo, "Go back to before this request", { asking = true })
        Box(
            Modifier
                .widthIn(max = room * 0.86f)
                .alpha(if (sending) 0.6f else 1f)
                .clip(RoundedCornerShape(topStart = Radius.panel, topEnd = Radius.panel, bottomStart = Radius.panel, bottomEnd = Radius.small))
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

/** One step of the helper's work. Tapping its row opens or closes its change or output on the computer. */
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
    Column(Modifier.fillMaxWidth().clip(shape).background(p.surface).border(1.dp, if (step.waiting) p.warning else p.border, shape)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control)
                .then(if (opens) Modifier.clickable(enabled = !busy, role = Role.Button, onClickLabel = hint) { press(step.element) } else Modifier)
                .semantics(mergeDescendants = true) { contentDescription = "${step.what}. ${step.state}${step.hint?.let { ", $it" }.orEmpty()}" }
                .padding(horizontal = 12.dp, vertical = Space.snug),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            if (step.running) CircularProgressIndicator(Modifier.size(16.dp), color = tint, strokeWidth = 2.dp) else SIcon(stepIcon(step), null, tint = tint, size = 16.dp)
            SText(step.what, Modifier.weight(1f), style = Mono, maxLines = 2)
            val trailing = step.hint ?: step.state.takeIf { it != "Done" }
            trailing?.let { SText(it, style = Type.caption, tone = if (step.failed) TextTone.Danger else TextTone.Secondary, maxLines = 1) }
            if (opens) SIcon(SovraIcons.Chevron, null, Modifier.rotate(if (step.open == true) 90f else 0f), tint = p.mutedText, size = 14.dp)
        }
        // While it waits, its note, change and answers are pinned above the message box instead.
        val change = step.change
        val output = step.output?.takeIf { it.isNotBlank() && change == null }
        if (!step.waiting && (step.note != null || change != null || output != null)) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                step.note?.let { SText(it, style = Type.caption, tone = if (step.refused) TextTone.Danger else TextTone.Secondary) }
                step.changes.forEach { ChangeView(it) }
                output?.let { Output(it) }
            }
        }
    }
}

/** A change as a code review shows it: one line per row, added and removed marked. */
@Composable
private fun ChangeView(change: CodeChange, tall: Boolean = false) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.small)).background(p.codeBackground)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.small, vertical = Space.compact), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SText(change.path, Modifier.weight(1f), style = Mono, tone = TextTone.Secondary, maxLines = 1)
            SText("+${change.added}", style = Mono.copy(color = p.addedText))
            SText("−${change.removed}", style = Mono.copy(color = p.removedText))
        }
        val lines = @Composable {
            SelectionContainer {
                Column(Modifier.horizontalScroll(rememberScrollState()).width(IntrinsicSize.Max).padding(bottom = Space.compact)) {
                    change.lines.forEach { line ->
                        val (background, color) = when (line.mark) {
                            '+' -> p.addedBackground to p.addedText
                            '−' -> p.removedBackground to p.removedText
                            '⋯' -> Color.Transparent to p.mutedText
                            else -> Color.Transparent to p.text
                        }
                        androidx.compose.material3.Text(
                            "${line.mark} ${line.text}", Modifier.fillMaxWidth().background(background).padding(horizontal = Space.small),
                            color = color, style = Mono, softWrap = false,
                        )
                    }
                }
            }
        }
        if (tall) lines() else Box(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) { lines() }
        if (change.more) SText("More lines changed than are shown. The rest is on your computer.", Modifier.padding(Space.small), style = Type.caption, tone = TextTone.Muted)
    }
}

/** What a command printed, opened on its newest lines. */
@Composable
private fun Output(text: String) {
    val p = LocalPalette.current
    SelectionContainer {
        Box(Modifier.fillMaxWidth().heightIn(max = 200.dp).clip(RoundedCornerShape(Radius.small)).background(p.codeBackground).verticalScroll(rememberEndScroll()).horizontalScroll(rememberScrollState())) {
            androidx.compose.material3.Text(text, Modifier.padding(Space.small), color = p.secondaryText, style = Mono, softWrap = false)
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
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                when {
                    item.done -> SIcon(SovraIcons.Check, null, tint = p.success, size = 16.dp)
                    item.doing -> CircularProgressIndicator(Modifier.size(14.dp), color = p.link, strokeWidth = 2.dp)
                    item.dropped -> SIcon(SovraIcons.Close, null, tint = p.mutedText, size = 16.dp)
                    else -> Box(Modifier.size(16.dp).padding(2.dp).border(1.5.dp, p.mutedText, RoundedCornerShape(999.dp)))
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
        // With little height, the one line that says what it is doing is what matters.
        if (!compact) working.details.forEach { SText(it, style = Type.caption, tone = TextTone.Secondary, maxLines = 2) }
    }
}

/**
 * The step that waits for you: what it is, why it asks, the change, and the answers. What
 * is asked scrolls when it is long (a big change, a short window, a phone on its side);
 * the answers stay in view under it while they fit. In very short panes the
 * whole card scrolls so every choice and the explanation remain reachable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Asking(step: CodeEntry.Step, busy: Boolean, limit: Dp, press: (UiElement) -> Unit, reply: (UiElement, String) -> Unit, collapsed: Boolean = false) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    val question = step.question
    // Words of your own: the button that opens Sovra's box for them, and what is typed here.
    var writing by remember(step.id) { mutableStateOf<UiElement?>(null) }
    var words by remember(step.id) { mutableStateOf("") }
    val density = LocalDensity.current
    var answersHeight by remember { mutableStateOf(Layout.control) }
    val inset = 12.dp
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
    Column(
        Modifier.alpha(if (collapsed) 0f else 1f).fillMaxWidth().heightIn(max = limit).clip(shape).background(p.surface).border(1.5.dp, p.warning, shape)
            // Keep unfinished answers and scroll state while Review request replaces the card.
            .then(if (collapsed) Modifier.clearAndSetSemantics {} else Modifier)
            .then(if (cramped) Modifier.verticalScroll(cardScroll) else Modifier).padding(inset),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        // When the choices cannot fit, the whole card scrolls. Otherwise the
        // explanation scrolls above pinned actions, as on a roomy screen.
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
                    SButton(toggle.label, { press(toggle.element) }, variant = ButtonVariant.Ghost, compact = true, enabled = !busy,
                        says = toggle.element.label)
                }
                step.changes.forEach { ChangeView(it, tall = true) }
                step.output?.takeIf { it.isNotBlank() && step.change == null }?.let { Output(it) }
            }
        }
        Column(
            Modifier.onSizeChanged { answersHeight = with(density) { it.height.toDp() } },
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) answers@ {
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
                                else "Let this agent change files without asking. It will still ask about commands.",
                                style = Type.caption, tone = TextTone.Secondary,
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

/** The message box, with what the helper may do, Undo and Run around it. */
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
    /** Whether there is room for the row of small actions above the box. */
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
    // The choices are a list Sovra opens above its own message box: open it there to read
    // them, and close it again if nothing is chosen.
    val toggleModes: () -> Unit = {
        val opening = !choosing
        choosing = opening
        val open = composer?.modes?.isNotEmpty() == true
        if (modeButton != null && opening != open) press(modeButton)
    }

    // The list steps aside with the pills: with little height and something pinned, the
    // message box and Stop keep the room. It is back when there is room again.
    if (pills && choosing && composer != null) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SText("How much may the helper do without asking?", Modifier.weight(1f).semantics { heading() }, style = Type.label)
                IconAction(SovraIcons.Close, "Close the choices", toggleModes, size = Layout.compactControl)
            }
            if (composer.modes.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = p.ring, strokeWidth = 2.dp)
                    SText("Getting the choices from your computer…", style = Type.caption, tone = TextTone.Secondary)
                }
            }
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                composer.modes.forEach { choice ->
                    val shape = RoundedCornerShape(Radius.button)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Layout.control)
                            .clip(shape)
                            .background(if (choice.chosen) p.selection else Color.Transparent)
                            .clickable(enabled = !busy, role = Role.RadioButton, onClickLabel = "Choose ${choice.label}") {
                                // Pressing a choice closes the list on the computer too.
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

    if (pills) FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        if (mode != null) Pill(SovraIcons.Lock, mode, "How much the helper may do: $mode. Change it", !busy, toggleModes)
        composer?.undo?.let { undo -> Pill(SovraIcons.Undo, "Undo changes", "Put every file the last request changed back the way it was", !busy) { press(undo) } }
        run?.let { Pill(SovraIcons.Play, it.label, "${it.label} this project", !busy && it.element.disabled != true) { press(it.element) } }
        deploy?.let { Pill(SovraIcons.Chip, "Deploy", it.label, !busy && it.element.disabled != true) { press(it.element) } }
    }

    val shape = RoundedCornerShape(Radius.panel)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.composerBackground)
            .border(if (focused) 1.5.dp else 1.dp, if (focused) p.composerFocusBorder else p.composerBorder, shape)
            .padding(Space.compact),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        Box(Modifier.weight(1f).heightIn(min = Layout.control).padding(start = 12.dp, top = 10.dp, bottom = 10.dp), contentAlignment = Alignment.CenterStart) {
            if (draft.isEmpty()) SText(if (composer?.working == true) "The helper is working. You can keep typing." else "Say what to build or change", tone = TextTone.Muted, maxLines = 1)
            BasicTextField(
                draft, onDraft,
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

/** A small rounded action above the message box. */
@Composable
private fun Pill(icon: ImageVector, label: String, hint: String, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(999.dp)
    // 36 dp tall with 4 dp of its row's spacing above and below: a 44 dp target.
    Row(
        Modifier
            .heightIn(min = Layout.control)
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(p.surface)
            .border(1.dp, p.border, shape)
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = hint }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        SIcon(icon, null, tint = p.link, size = 16.dp)
        SText(label, style = Type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------
// Starting: a request waiting for its project, or nothing open yet
// ---------------------------------------------------------------------------------------

@Composable
private fun Start(store: RemoteStore, start: CodeStart, busy: Boolean, press: (UiElement) -> Unit, onProjects: () -> Unit) {
    var folder by rememberSaveable { mutableStateOf("") }
    var browsing by rememberSaveable { mutableStateOf(false) }
    // What the box was last filled with from the computer: the folder Sovra suggests goes
    // in until the person types a place of their own, and never over their typing.
    var filled by rememberSaveable { mutableStateOf<String?>(null) }
    // A request from chat starts a new project: Sovra asks where to save it first.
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
    // This is the paired folder browser. Opening a native picker on the desktop
    // would leave the phone unable to see the choices or dismiss the window.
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
            Modifier.semantics { heading() }, style = Type.pageTitle,
        )
        start.request?.let { request ->
            Card(Modifier.fillMaxWidth()) {
                SText("Your request", style = Type.caption, tone = TextTone.Secondary)
                SText(request)
                SText(
                    if (start.sends) "The helper starts on it as soon as you choose." else "Open a project and it will be waiting in the message box.",
                    style = Type.caption, tone = TextTone.Secondary,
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
            // The first thing asked, as on the computer: the folder, one press to start.
            Card {
                SText("Folder for the new project", style = Type.label)
                SText(
                    "Your new project gets a folder of its own on your computer. Keep this one or choose another place. Nothing is made until you start.",
                    style = Type.caption, tone = TextTone.Secondary,
                )
                SearchBox(folder, { folder = it }, "~/Projects/my-app", onSearch = open, icon = SovraIcons.Folder, clearLabel = "Clear the folder")
                SButton("Choose another folder…", { browsing = true }, Modifier.fillMaxWidth(), enabled = !busy)
                // The box shows one line; the end of a path is the new folder's name.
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
            if (start.request != null) "Choose another project" else "Choose one of your projects", onProjects, Modifier.fillMaxWidth(),
            variant = if (start.keepWorking == null) ButtonVariant.Primary else ButtonVariant.Secondary, enabled = !busy,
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
    var query by rememberSaveable { mutableStateOf("") }
    var browsing by rememberSaveable { mutableStateOf(false) }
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
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        PaneTitle("Your projects", "Back to the conversation", onBack, subtitle = current?.let { "Open now: $it" })
        if (projects == null) {
            Waiting("Getting your projects from your computer…", spinning = true)
            return@Column
        }
        if (modern) {
            // Use the board’s exact paths, including empty projects. A Resume button
            // identifies an agent in the current project, never another repository.
            val folders = board.projects.filter { it.name.contains(query, true) || it.folder.contains(query, true) }
            if (board.projects.size > 5 || query.isNotEmpty()) SearchBox(query, { query = it }, "Find a project")
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                if (folders.isEmpty()) item {
                    SText(if (query.isNotEmpty()) "No matching projects" else "No projects yet", tone = TextTone.Secondary)
                }
                items(folders, key = { it.folder }) { project ->
                    val count = board.agentsIn(project.folder).size
                    ProjectOption(project.name, "${project.folder} · ${agentCount(count)}", project.folder == currentFolder) {
                        onProjectAgents(project.folder)
                    }
                }
                if (starting?.request != null && projects.rows.isNotEmpty()) {
                    item { SText("Continue with an agent", style = Type.label) }
                    items(projects.rows.filter { it.title.contains(query, true) }, key = { it.element.target }) { row ->
                        ListRow(row.title, icon = SovraIcons.Team, enabled = !busy) { onOpen(row.title) }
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
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (projects.rows.isEmpty()) item {
                SText(if (archived?.chosen == true) "No archived projects." else "No projects yet. Start one in a folder from the Start page.", Modifier.padding(Space.small), tone = TextTone.Secondary)
            }
            items(projects.rows, key = { it.element.target }) { row ->
                ListRow(
                    row.title,
                    subtitle = when {
                        row.archived -> "Archived. Tap to bring it back"
                        row.working -> "The helper is working here"
                        row.open -> "Open now"
                        else -> null
                    },
                    enabled = !busy, hint = if (row.archived) "Restore ${row.title}" else "Open ${row.title}", icon = SovraIcons.Folder,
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
                    ListRow(changed.label, subtitle = if (changed.chosen) "Tap a file to see what changed" else "Tap to list them", enabled = !busy, icon = SovraIcons.Compose, chevron = false) { press(changed.element) }
                }
                items(files.changes, key = { "change-${it.element.target}" }) { change ->
                    FileRow(change.label, SovraIcons.Compose, 1, p.warning, !busy, "See the change to ${change.label}") { onOpen(change.element) }
                }
                item(key = "changed-end") { Box(Modifier.fillMaxWidth().padding(vertical = Space.small).height(1.dp).background(p.border)) }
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
            .clip(RoundedCornerShape(Radius.button))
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
                    SButton(tab.label, { if (!tab.chosen) press(tab.element) }, compact = true, variant = if (tab.chosen) ButtonVariant.Secondary else ButtonVariant.Ghost, enabled = !busy, hint = "Show ${tab.label}")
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
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.small)).background(p.codeBackground).horizontalScroll(rememberScrollState())) {
                androidx.compose.material3.Text(document.text, Modifier.padding(Space.small), color = p.text, style = Mono, softWrap = false)
            }
        }
        if (document.more) SText("This is the start of a long file. The rest is on your computer.", style = Type.caption, tone = TextTone.Muted)
    }
}
