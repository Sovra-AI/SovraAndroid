/*
 * The conversation with the helper, which is what Code is. The words run under the row on top and
 * under the message box. What waits for the person, what the helper does now and the box stand over
 * them at the bottom, and the last line rests clear of all that.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.CodeConversation
import ai.sovra.remote.protocol.CodeDrafts
import ai.sovra.remote.protocol.CodeEntry
import ai.sovra.remote.protocol.CodeLine
import ai.sovra.remote.protocol.CodeScreen
import ai.sovra.remote.protocol.CodeWay
import ai.sovra.remote.protocol.CodeWayBack
import ai.sovra.remote.protocol.NOT_BACK
import ai.sovra.remote.protocol.SavedOutput
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.closeCodeModes
import ai.sovra.remote.protocol.codeElsewhere
import ai.sovra.remote.protocol.codeFinish
import ai.sovra.remote.protocol.codeLines
import ai.sovra.remote.protocol.elsewhere
import ai.sovra.remote.protocol.planPlace
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.replyInCode
import ai.sovra.remote.protocol.stopCode
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private data class Sent(val text: String, /** `updatedAt` when sending finished. */ val doneAt: Long?)

/** Below this much height for the conversation, the pinned card and the box come first. */
private val SHORT = 420.dp

/** What the message box needs until it has been measured. */
private val BOX_ROOM = 60.dp

/** What the row on top leaves free under itself. A card that waits may use it. */
private val UNDER_ROW = 8.dp

/** From this width a low window has the card beside the conversation. */
private val CARD_BESIDE = 480.dp

/** What the card needs there for its two answers side by side. */
private val CARD_WIDTH = 290.dp

private val CARD_GAP = 16.dp

/** With less than this over the box, the goal and the messages that wait are one line beside a card that waits. */
private val ROWS_LEAST = Layout.control * 2

/** What the goal and the messages that wait leave to the conversation, with the line that says what it does now. */
private val WORDS_ROOM = 160.dp

/**
 * @param topRoom how much of the top is under the row that floats there.
 * @param bottomRoom how much of the end is under the tabs.
 * @param top told whether the first line is in sight, and moved by reading, so that the row can give way.
 * @param wide the sheets stand in the middle of the window.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Talk(
    store: RemoteStore, code: CodeScreen, live: Boolean, busy: Boolean, session: String?, previews: List<SavedOutput>,
    topRoom: Dp, bottomRoom: Dp, top: ChatTopState, wide: Boolean, press: (UiElement) -> Unit, back: CodeReturn, onPart: (CodePane) -> Unit,
) {
    // In a wide window the row on top has a place of its own.
    val under = top.takeIf { !wide }
    val state by store.state.collectAsState()
    val talk = code.conversation
    val composer = code.composer
    val drafts = remember(store, session) { CodeDrafts(store.drafts, session) }
    var draft by rememberSaveable(session) { mutableStateOf(drafts.message) }
    val write: (String) -> Unit = {
        draft = it
        drafts.message = it
    }
    // After Android put the app away only the page still has the words.
    LaunchedEffect(drafts) { if (drafts.message.isEmpty()) drafts.message = draft }
    var sent by remember { mutableStateOf<Sent?>(null) }
    LaunchedEffect(state.updatedAt, sent) {
        val done = sent?.doneAt ?: return@LaunchedEffect
        if (state.updatedAt > done) sent = null
    }
    if (talk == null) {
        SideEffect { top.empty = true }
        val start = code.start
        UnderGlass(under, bottomRoom) {
            if (start != null) Start(store, start, busy, press, topRoom, bottomRoom, onFolder = { back.open(it, start.request) }, onProjects = { onPart(CodePane.Projects) })
            else Elsewhere(code, back, busy, topRoom, bottomRoom) { onPart(CodePane.Projects) }
        }
        return
    }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || busy || sent != null) return
        sent = Sent(text, null)
        write("")
        store.launch {
            if (store.sendCode(text)) sent = Sent(text, System.currentTimeMillis()) else {
                sent = null
                drafts.unsent(text)
                draft = drafts.message
            }
        }
    }

    val waiting = talk.waiting
    val card = rememberAskingCard(waiting, drafts)
    // Something that could not be sent can come back while another page was open, and an answer can outlive its step.
    LaunchedEffect(state, card) {
        drafts.settle(waiting)
        draft = drafts.message
        card.read()
    }
    val density = LocalDensity.current
    // The box; with the rows on it; and with what the helper does or waits for as well.
    var typingHeight by remember { mutableStateOf(BOX_ROOM) }
    var boxHeight by remember { mutableStateOf(BOX_ROOM) }
    var overHeight by remember { mutableStateOf(BOX_ROOM) }
    var composerFocused by remember { mutableStateOf(false) }
    val typing = composerFocused && WindowInsets.isImeVisible
    // Without the room for a card beside the message box, it takes the place of the box when it is asked for.
    var reviewing by rememberSaveable(waiting?.let(drafts::keyOf)) { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight - bottomRoom - (topRoom - UNDER_ROW).coerceAtLeast(0.dp)
        val short = height < SHORT
        val pinned = waiting != null || talk.working != null
        // The rows come after everything else that must fit. Told from the box alone: they would come and go for ever otherwise.
        val spare = height - typingHeight - Space.small * 2
        val tight = spare < Layout.control
        BackHandler(enabled = waiting != null && reviewing) { reviewing = false }
        // In a low window the request stands beside the conversation, as there is no height for both.
        // Fixed geometry threshold: never multiply by fontScale so large text on tablets still splits.
        // Not while something is typed under the conversation: with the keyboard there is no height for a card at all.
        val split = waiting != null && short && maxWidth >= CARD_BESIDE && !typing
        val need = if (waiting == null || split) null else card.need(density, short)
        val least = if (waiting == null || split) 0.dp else card.least(density, short)
        val rowsLimit = maxOf(
            minOf(height * 0.4f, spare - Layout.control - Space.small),
            minOf(height * 0.55f, spare - WORDS_ROOM * density.fontScale.coerceIn(1f, 1.5f)),
        ).let { most ->
            // What the helper waits for has the first right to the room: they shrink to one line, and then step aside.
            when {
                need == null || spare - need - Space.small >= ROWS_LEAST -> if (need == null) most else minOf(most, spare - need - Space.small)
                spare - least - Space.small >= Layout.control -> minOf(most, Layout.control)
                else -> 0.dp
            }
        }
        // Less than its title, two lines of the step and one answer is no card. The way to it is at the box then.
        val noRoom = waiting != null && !split && spare < least
        val instead = noRoom && reviewing && !typing
        val reviewInComposer = noRoom && !instead
        // Its answers side by side where the conversation keeps enough beside it.
        val share = (CARD_WIDTH * density.fontScale / maxWidth).coerceIn(0.4f, 0.56f)
        // Beside the conversation it stands beside the box as well, and has the whole height.
        val room = (
            when {
                split -> maxHeight - topRoom - bottomRoom
                instead -> height - Space.small
                else -> height - boxHeight - Space.small * 2
            }
            ).coerceAtLeast(0.dp)
        val comfortable = if (short || instead) room else minOf(height * 0.6f, room, 440.dp)
        val asking: @Composable () -> Unit = {
            if (waiting != null) Asking(
                waiting, card, busy, comfortable, room, short,
                press = { button -> store.launch { store.perform { pressInCode(it, button.ref(), waiting) } } },
                reply = { open, words -> store.launch { if (!store.perform { replyInCode(it, open.ref(), words, waiting, session) }) card.again(words) } },
                collapsed = reviewInComposer, onClose = if (instead) ({ reviewing = false }) else null,
            )
        }

        // Without any room the words are neither seen nor read aloud behind the card, nor through the glass.
        val seen = if (tight || instead) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier
        CodePanes(
            Modifier.fillMaxSize().then(if (split) Modifier.padding(top = topRoom, bottom = bottomRoom) else Modifier),
            hasDetail = split, split = split, splitGap = CARD_GAP, detailShare = share.takeIf { split },
            conversation = {
                // Beside the card the conversation ends where the tabs begin.
                val over = if (split) (overHeight - bottomRoom).coerceAtLeast(0.dp) else overHeight
                val listTop = if (split || topRoom == 0.dp) Space.hair + Layout.glassGap else topRoom + Space.small
                UnderGlass(under.takeIf { !split }, over, softTop = true) {
                    Box(Modifier.fillMaxSize().then(seen)) {
                        Conversation(
                            store, code, talk, session, previews, sent, busy, press, top, wide,
                            topRoom = listTop, bottomRoom = clearOf(over), onPart = onPart,
                        )
                    }
                }
            },
        ) { if (split) asking() }

        val enabled = live && !busy
        val rows = rowsLimit >= Layout.control && (code.goalChoice != null || code.goalCard != null || composer?.queued?.isNotEmpty() == true)
        val pills = !(short && pinned)
        val working = talk.working.takeIf { waiting == null && !tight }
        // Only the box is glass. All else here has a solid ground of its own.
        Column(
            Modifier.align(if (split) Alignment.BottomStart else Alignment.BottomCenter)
                .padding(end = if (split) (maxWidth - CARD_GAP) * share + CARD_GAP else 0.dp).widthIn(max = Layout.readable).fillMaxWidth()
                .onSizeChanged { overHeight = with(density) { it.height.toDp() } }.padding(bottom = bottomRoom),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            if (!split) asking()
            working?.let { WorkingLine(it, talk.plan, compact = short) }
            if (!instead) Column(
                Modifier.onSizeChanged { boxHeight = with(density) { it.height.toDp() } },
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (rows) GoalAndWaiting(code.goalCard, code.goalChoice, composer?.queued.orEmpty(), rowsLimit, oneLine = waiting != null && rowsLimit < ROWS_LEAST, enabled, press)
                MessageBox(
                    draft, write, composer, code.bar.run, code.bar.deploy, live, busy,
                    canSend = live && !state.working && sent == null && draft.isNotBlank() && composer?.box != null,
                    wide = wide, pills = pills, onReview = if (reviewInComposer) ({ reviewing = true }) else null,
                    onSend = ::send, onStop = { store.launch { store.perform { stopCode(it) } } }, onModel = { onPart(CodePane.More) },
                    onFocus = { composerFocused = it }, press = press, closeModes = { store.launch { store.perform { closeCodeModes(it) } } },
                    measured = Modifier.onSizeChanged { typingHeight = with(density) { it.height.toDp() } },
                )
            }
        }
    }
}

@Composable
private fun Conversation(
    store: RemoteStore, code: CodeScreen, talk: CodeConversation, session: String?, previews: List<SavedOutput>, sent: Sent?,
    busy: Boolean, press: (UiElement) -> Unit, top: ChatTopState, wide: Boolean, topRoom: Dp, bottomRoom: Dp, onPart: (CodePane) -> Unit,
) {
    val working = talk.working != null || code.composer?.working == true
    val empty = talk.entries.isEmpty() && sent == null && talk.working == null && talk.plan.isEmpty()
    SideEffect { top.empty = empty }
    if (empty) return EmptyTalk(code.bar.project, wide, topRoom, bottomRoom)
    val list = rememberLazyListState()
    val follow = remember(list, session) { FollowEnd(list) }
    // Whoever read further up is still there after the window turned or another part was open.
    var reading by rememberSaveable(session) { mutableStateOf(false) }
    var placed by remember(follow) { mutableStateOf(!reading) }
    LaunchedEffect(follow) {
        if (!placed) {
            snapshotFlow { list.layoutInfo.totalItemsCount }.first { it > 0 }
            follow.onPostScroll(Offset(0f, 1f), Offset.Zero, NestedScrollSource.UserInput)
            placed = true
        }
        launch { snapshotFlow { follow.following }.collect { reading = !it } }
        follow.run()
    }
    LaunchedEffect(sent != null) { if (sent != null) follow.resume() }
    LaunchedEffect(list, top) { snapshotFlow { !list.canScrollBackward }.collect { top.atTop = it } }
    val lines = remember(talk.entries) { codeLines(talk.entries) }
    val finish = remember(talk.entries, talk.plan, working, talk.waiting != null) { codeFinish(talk.entries, talk.plan, working, talk.waiting != null) }
    val result = LocalNewestResult.current
    val pictures = remember(previews) { previews.associateBy { it.title } }
    // The conversation shows a picture of this turn already.
    val pictured = talk.entries.takeLastWhile { it !is CodeEntry.Request }.any { it is CodeEntry.Note && it.text in pictures }
    val line: @Composable (CodeLine) -> Unit = { line ->
        when (line) {
            is CodeLine.Folded -> FoldedSteps(line, busy || talk.working != null, press)
            is CodeLine.One -> when (val entry = line.entry) {
                is CodeEntry.Request -> RequestBubble(
                    entry.text,
                    rewind = entry.rewind?.takeIf { !busy && talk.working == null }?.let { button -> { press(button) } },
                    fork = entry.fork?.takeIf { !busy && talk.working == null }?.let { button -> { press(button) } },
                )
                is CodeEntry.Reply -> Box(Modifier.semantics(mergeDescendants = true) { contentDescription = "The helper: ${entry.text}" }) { Markdown(entry.text) }
                is CodeEntry.Step -> StepLine(entry, busy || talk.working != null, press)
                is CodeEntry.Note -> {
                    val item = pictures[entry.text]
                    if (session != null && item != null) CodePreview(store, session, item, previewCaption(talk, entry.id))
                    else if (finish != null && entry == finish.note) FinishCard(
                        finish, result, pictured = !pictured, busy = busy,
                        onChanges = if (code.bar.review != null) ({ onPart(CodePane.Review) }) else null,
                        onUndo = code.composer?.undo?.takeIf { it.disabled != true }?.let { button -> { press(button) } },
                    )
                    else NoteLine(entry)
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // On a large screen the lines stay as long as they are pleasant to read, and the whole width still scrolls.
        val side = ((maxWidth - Layout.readable) / 2).coerceAtLeast(0.dp)
        ClearOfWhatFloats(topRoom, { bottomRoom }) {
            LazyColumn(
                Modifier.fillMaxSize().nestedScroll(top).nestedScroll(follow), list,
                contentPadding = PaddingValues(start = side, end = side, top = topRoom, bottom = bottomRoom),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (code.partial) item(key = "partial") {
                    SText("This conversation is very long. Its oldest parts are on your computer.", style = Type.caption, tone = TextTone.Muted)
                }
                val plan = planPlace(lines, finish)
                val mine = { if (sent != null) item(key = "sent") { RequestBubble(sent.text, sending = sent.doneAt == null) } }
                items(lines.take(plan), key = ::lineKey) { line(it) }
                if (plan == lines.size) mine()
                if (talk.plan.isNotEmpty()) item(key = "plan") { PlanLine(talk.plan) }
                items(lines.drop(plan), key = ::lineKey) { line(it) }
                if (plan < lines.size) mine()
                // A pane beside the conversation has the same buttons.
                if (result != null && finish == null && !result.beside) item(key = "result") { ResultRow(result) }
            }
        }
    }
}

private fun lineKey(line: CodeLine) = when (line) {
    is CodeLine.Folded -> "fold-${line.steps.first().id}"
    is CodeLine.One -> line.entry.id
}

@Composable
private fun EmptyTalk(project: String?, wide: Boolean, topRoom: Dp, bottomRoom: Dp) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = topRoom, bottom = bottomRoom + Space.small, start = Space.small, end = Space.small),
    // On a phone the words are where the thumb and the box are.
    verticalArrangement = Arrangement.spacedBy(Space.small, if (wide) Alignment.CenterVertically else Alignment.Bottom),
    horizontalAlignment = if (wide) Alignment.CenterHorizontally else Alignment.Start,
) {
    Column(Modifier.widthIn(max = Layout.readable), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SText("What should the helper do?", Modifier.semantics { heading() }, style = Type.pageTitle)
        SText("Say what to build or change in ${project ?: "this project"}. The helper works on your computer and shows each step here.", tone = TextTone.Secondary)
        LocalNewestResult.current?.takeIf { !it.beside }?.let { ResultRow(it) }
    }
}

/**
 * The way back to the conversation while the computer shows something else.
 *
 * @property session the session that is open there.
 * @property failed it was tried, and the conversation did not come.
 * @property chosen the project that was chosen there. The open session is one of the project before, so nothing leads back to it.
 * @property sessions shows the sessions of that project here.
 * @property open opens a folder there, for the request that waits, if there is one.
 */
internal class CodeReturn(val session: String?, val failed: Boolean, val chosen: String?, val sessions: (() -> Unit)?, val open: (String, String?) -> Unit, val go: () -> Unit)

/** The computer shows something that it keeps to itself. Only somebody there can leave it. */
@Composable
internal fun ComputerIsClosed(modifier: Modifier, onLook: () -> Unit) = CodeWaiting(
    "Your computer is on a private page, such as its own terminal. Leave that page there, and Code comes back.",
    modifier, spinning = false,
) { SButton("Look again", onLook, pill = true) }

/** The conversation is not what the computer shows right now: say what is, and offer the way back. */
@Composable
private fun Elsewhere(code: CodeScreen, back: CodeReturn, busy: Boolean, topRoom: Dp, bottomRoom: Dp, onProjects: () -> Unit) = CodeWaiting(
    when {
        back.failed -> NOT_BACK
        back.chosen != null && code.overview != null -> "Your computer is showing the sessions of ${back.chosen}."
        back.chosen != null && code.gitMap != null -> "Your computer is showing the Git history of ${back.chosen}."
        else -> codeElsewhere(code)
    },
    Modifier.padding(top = topRoom, bottom = clearOf(bottomRoom)), spinning = busy,
) {
    when {
        back.sessions != null -> SButton("See its sessions", back.sessions, variant = ButtonVariant.Primary, pill = true)
        remember(code) { CodeWayBack().next(code, back.session) } == CodeWay.None ->
            SButton("Choose a project", onProjects, variant = ButtonVariant.Primary, pill = true, enabled = !busy)
        else -> SButton(
            if (back.failed) "Try again" else if (code.elsewhere && back.session.isNullOrBlank()) "Start something new" else "Show the conversation",
            back.go, variant = ButtonVariant.Primary, pill = true, enabled = !busy,
        )
    }
}

/** How an earlier turn ended, or what went wrong: with a sign, as red alone is not one. */
@Composable
private fun NoteLine(note: CodeEntry.Note) = Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
    if (note.problem) SIcon(SovraIcons.Alert, null, tint = LocalPalette.current.danger, size = 18.dp)
    SText(note.text, style = if (note.problem) Type.body else Type.caption, tone = if (note.problem) TextTone.Danger else TextTone.Secondary)
}

private fun previewCaption(talk: CodeConversation, id: String): String {
    for (entry in talk.entries.drop(talk.entries.indexOfFirst { it.id == id } + 1)) {
        if (entry is CodeEntry.Request) return "Result preview"
        if (entry is CodeEntry.Note && entry.problem) return "Last successful preview"
    }
    return if (talk.working == null && talk.waiting == null) "Result preview" else "Visual preview"
}

/** What the person asked for. The two rare things to do about it are behind one quiet button, in words. */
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
        val widest = maxWidth * 0.82f
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (rewind != null || fork != null) RequestMenu(text, rewind?.let { { asking = true } }, fork)
            Box(
                Modifier
                    .weight(1f, fill = false)
                    .widthIn(max = widest)
                    .alpha(if (sending) 0.6f else 1f)
                    .clip(RoundedCornerShape(topStart = Radius.panel, topEnd = Radius.panel, bottomStart = Radius.panel, bottomEnd = Radius.tail))
                    .background(p.userBubble)
                    .semantics(mergeDescendants = true) { contentDescription = if (sending) "Sending: $text" else "You: $text" }
                    .padding(horizontal = 18.dp, vertical = 11.dp),
            ) { SText(text) }
        }
    }
}

@Composable
private fun RequestMenu(text: String, onRewind: (() -> Unit)?, onFork: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Radius.control)
    Box {
        IconAction(CodeIcons.Dots, "More for “${text.lineSequence().first().take(60)}”", { open = true }, tint = LocalPalette.current.secondaryText)
        DropdownMenu(open, { open = false }, Modifier.glass(shape), shape = shape, containerColor = Color.Transparent, shadowElevation = 0.dp) {
            onRewind?.let {
                DropdownMenuItem(
                    { SText("Go back to before this request") }, { open = false; it() },
                    leadingIcon = { SIcon(SovraIcons.Undo, null, tint = LocalPalette.current.secondaryText, size = 20.dp) },
                )
            }
            onFork?.let {
                DropdownMenuItem(
                    { SText("Start a new session from before this request") }, { open = false; it() },
                    leadingIcon = { SIcon(SovraIcons.Sessions, null, tint = LocalPalette.current.secondaryText, size = 20.dp) },
                )
            }
        }
    }
}
