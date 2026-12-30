/*
 * The conversation with the helper, which is what Code is. The words run under the row on top and
 * under the message box. What waits for the person, what the helper does now and the box stand over
 * them at the bottom, and the last line rests clear of all that.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.CodeConversation
import ai.sovra.remote.protocol.CodeEntry
import ai.sovra.remote.protocol.CodeLine
import ai.sovra.remote.protocol.CodeScreen
import ai.sovra.remote.protocol.SavedOutput
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.codeFinish
import ai.sovra.remote.protocol.codeLines
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.replyInCode
import ai.sovra.remote.protocol.showCodeConversation
import ai.sovra.remote.protocol.stopCode
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
import kotlin.math.abs

private data class Sent(val text: String, /** `updatedAt` when sending finished. */ val doneAt: Long?)

/** Below this much height for the conversation, the pinned card and the box come first. */
private val SHORT = 420.dp

/** What the message box needs until it has been measured. */
private val BOX_ROOM = 60.dp

/** How far the words fade over what floats at the bottom. */
private val FADE = 24.dp

/** What the row on top leaves free under itself. A card that waits may use it. */
private val UNDER_ROW = 8.dp

/**
 * @param topRoom how much of the top is under the row that floats there.
 * @param top told whether the first line is in sight, and moved by reading, so that the row can give way.
 * @param wide the sheets stand in the middle of the window.
 */
@Composable
internal fun Talk(
    store: RemoteStore, code: CodeScreen, live: Boolean, busy: Boolean, session: String?, previews: List<SavedOutput>,
    topRoom: Dp, top: ChatTopState, wide: Boolean, press: (UiElement) -> Unit, onPart: (CodePane) -> Unit,
) {
    val state by store.state.collectAsState()
    val talk = code.conversation
    val composer = code.composer
    val draftKey = "code:$session"
    var draft by rememberSaveable(draftKey) { mutableStateOf(store.drafts[draftKey].orEmpty()) }
    val write: (String) -> Unit = {
        draft = it
        if (it.isEmpty()) store.drafts.remove(draftKey) else store.drafts[draftKey] = it
    }
    // Words that could not be sent while another part was open are back with the conversation.
    LaunchedEffect(draftKey) { if (draft.isEmpty()) draft = store.drafts[draftKey].orEmpty() else store.drafts[draftKey] = draft }
    var sent by remember { mutableStateOf<Sent?>(null) }
    LaunchedEffect(state.updatedAt, sent) {
        val done = sent?.doneAt ?: return@LaunchedEffect
        if (state.updatedAt > done) sent = null
    }
    if (talk == null) {
        SideEffect { top.empty = true }
        val start = code.start
        UnderGlass {
            if (start != null) Start(store, start, busy, press, topRoom, onProjects = { onPart(CodePane.Projects) })
            else Elsewhere(code, busy, topRoom, onProjects = { onPart(CodePane.Projects) }) { store.launch { store.perform { showCodeConversation(it) } } }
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
                write(text)
            }
        }
    }

    val waiting = talk.waiting
    val own = rememberOwnWords(waiting?.id)
    val density = LocalDensity.current
    // The box; with the rows on it; and with what the helper does or waits for as well.
    var typingHeight by remember { mutableStateOf(BOX_ROOM) }
    var boxHeight by remember { mutableStateOf(BOX_ROOM) }
    var overHeight by remember { mutableStateOf(BOX_ROOM) }
    var composerFocused by remember { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight - (topRoom - UNDER_ROW).coerceAtLeast(0.dp)
        val short = height < SHORT
        val pinned = waiting != null || talk.working != null
        // The rows come after everything else that must fit. Told from the box alone: they would come and go for ever otherwise.
        val spare = height - typingHeight - Space.small * 2
        val tight = spare < Layout.control
        val rowsLimit = minOf(height * 0.4f, spare - Layout.control - Space.small)
        val room = (height - boxHeight - Space.small * 2).coerceAtLeast(0.dp)
        // In a low, wide window the request stands beside the conversation, as there is no height for both.
        // Fixed geometry threshold: never multiply by fontScale so large text on tablets still splits.
        val split = waiting != null && short && maxWidth >= CODE_SPLIT_WIDTH
        val limit = if (split) room else minOf(if (short) room else height * 0.6f, room, 440.dp)
        val reviewInComposer = composerFocused && waiting != null && limit < Layout.control
        val asking: @Composable () -> Unit = {
            if (waiting != null) Asking(
                waiting, own, busy, if (reviewInComposer) 0.dp else limit,
                press = { button -> store.launch { store.perform { pressInCode(it, button.ref(), waiting) } } },
                reply = { open, words -> store.launch { if (!store.perform { replyInCode(it, open.ref(), words, waiting) }) own.again(words) } },
                collapsed = reviewInComposer,
            )
        }

        CodePanes(
            // Without any room the words are neither seen nor read aloud behind the card.
            Modifier.fillMaxSize().then(if (split) Modifier.padding(top = topRoom, bottom = boxHeight + Space.small) else Modifier)
                .alpha(if (tight) 0f else 1f).then(if (tight) Modifier.clearAndSetSemantics {} else Modifier),
            hasDetail = split, split = split,
            conversation = {
                UnderGlass {
                    Conversation(
                        store, code, talk, session, previews, sent, busy, press, top, wide,
                        topRoom = if (split) 0.dp else topRoom, bottomRoom = if (split) 0.dp else overHeight, onPart = onPart,
                    )
                }
            },
        ) { if (split) asking() }

        val enabled = live && !busy
        val rows = rowsLimit >= Layout.control && (code.goalChoice != null || code.goalCard != null || composer?.queued?.isNotEmpty() == true)
        val pills = !(short && pinned)
        val working = talk.working.takeIf { waiting == null && !tight }
        // Whatever has no ground of its own must not stand on the words behind it.
        BottomFade(overHeight, solid = working != null || rows || waiting != null || (pills && offersPills(composer)))
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = Layout.readable).fillMaxWidth()
                .onSizeChanged { overHeight = with(density) { it.height.toDp() } },
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            if (!split) asking()
            working?.let { WorkingLine(it, talk.plan, compact = short) }
            Column(
                Modifier.onSizeChanged { boxHeight = with(density) { it.height.toDp() } },
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (rows) GoalAndWaiting(code.goalCard, code.goalChoice, composer?.queued.orEmpty(), rowsLimit, enabled, press)
                MessageBox(
                    draft, write, composer, code.bar.run, code.bar.deploy, live, busy,
                    canSend = live && !state.working && sent == null && draft.isNotBlank() && composer?.box != null,
                    wide = wide, pills = pills, reviewRequest = reviewInComposer,
                    onSend = ::send, onStop = { store.launch { store.perform { stopCode(it) } } }, onModel = { onPart(CodePane.More) },
                    onFocus = { composerFocused = it }, press = press,
                    modifier = Modifier.onSizeChanged { typingHeight = with(density) { it.height.toDp() } },
                )
            }
        }
    }
}

/** The words fade into the page before they reach what stands over them; the box alone lets them run on behind it. */
@Composable
private fun BottomFade(over: Dp, solid: Boolean) {
    val canvas = LocalPalette.current.canvas
    Box(
        Modifier.fillMaxSize().drawBehind {
            val from = (size.height - (over + FADE).toPx()).coerceAtLeast(0f)
            val height = size.height - from
            if (height <= 0f) return@drawBehind
            val full = if (solid) (FADE.toPx() / height).coerceIn(0.01f, 1f) else 0.99f
            drawRect(
                Brush.verticalGradient(0f to canvas.copy(alpha = 0f), full to canvas, 1f to canvas, startY = from, endY = size.height),
                topLeft = Offset(0f, from), size = Size(size.width, height),
            )
        },
    )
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
    // More or less of the end is covered now: whoever was at the end still is.
    LaunchedEffect(follow, bottomRoom, placed) { if (placed && follow.following) follow.toEnd() }
    LaunchedEffect(list, top) { snapshotFlow { !list.canScrollBackward }.collect { top.atTop = it } }
    val lines = remember(talk.entries) { codeLines(talk.entries) }
    val finish = remember(talk.entries, talk.plan, working, talk.waiting != null) { codeFinish(talk.entries, talk.plan, working, talk.waiting != null) }
    val result = LocalNewestResult.current
    val pictures = remember(previews) { previews.associateBy { it.title } }
    // The conversation shows a picture of this turn already.
    val pictured = talk.entries.takeLastWhile { it !is CodeEntry.Request }.any { it is CodeEntry.Note && it.text in pictures }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // On a large screen the lines stay as long as they are pleasant to read, and the whole width still scrolls.
        val side = ((maxWidth - Layout.readable) / 2).coerceAtLeast(0.dp)
        ClearOfWhatFloats(topRoom, bottomRoom) {
            LazyColumn(
                Modifier.fillMaxSize().nestedScroll(top).nestedScroll(follow), list,
                contentPadding = PaddingValues(start = side, end = side, top = topRoom + Space.small, bottom = bottomRoom + Space.medium),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (code.partial) item(key = "partial") {
                    SText("This conversation is very long. Its oldest parts are on your computer.", style = Type.caption, tone = TextTone.Muted)
                }
                items(lines, key = { line -> if (line is CodeLine.Folded) "fold-${line.steps.first().id}" else (line as CodeLine.One).entry.id }) { line ->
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
                sent?.let { item(key = "sent") { RequestBubble(it.text, sending = it.doneAt == null) } }
                if (talk.plan.isNotEmpty()) item(key = "plan") { PlanLine(talk.plan) }
                // A pane beside the conversation has the same buttons.
                if (result != null && finish == null && !result.beside) item(key = "result") { ResultRow(result) }
            }
        }
    }
}

/** What a keyboard or a screen reader goes to scrolls into view between the row on top and the box, and not behind them. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClearOfWhatFloats(top: Dp, bottom: Dp, list: @Composable () -> Unit) {
    val density = LocalDensity.current
    val spec = remember(top, bottom, density) {
        val above = with(density) { top.toPx() }
        val under = with(density) { bottom.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val up = offset - above
                val down = offset + size - (containerSize - under)
                // In view, or too tall to be: it stays. Otherwise the shorter way.
                return if ((up >= 0) == (down <= 0)) 0f else if (abs(up) < abs(down)) up else down
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = list)
}

@Composable
private fun EmptyTalk(project: String?, wide: Boolean, topRoom: Dp, bottomRoom: Dp) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = topRoom + Space.small, bottom = bottomRoom + Space.large, start = Space.small, end = Space.small),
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

/** The conversation is not what the computer shows right now: say what is, and offer the way back. */
@Composable
private fun Elsewhere(code: CodeScreen, busy: Boolean, topRoom: Dp, onProjects: () -> Unit, onReturn: () -> Unit) {
    val choose = code.overview != null && code.bar.agents == null
    CodeWaiting(
        when {
            code.overview != null -> "Your computer is showing your sessions."
            code.projects != null -> "Your computer is showing your projects."
            code.viewer != null -> "Your computer is showing a file."
            code.files != null -> "Your computer is showing this project’s files."
            code.review != null -> "Your computer is showing Review changes."
            code.gitMap != null -> "Your computer is showing Git history."
            else -> "Your computer is showing another part of Code."
        },
        Modifier.padding(top = topRoom), spinning = busy,
    ) {
        SButton(if (choose) "Choose a project" else "Show the conversation", if (choose) onProjects else onReturn, variant = ButtonVariant.Primary, pill = true, enabled = !busy)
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
