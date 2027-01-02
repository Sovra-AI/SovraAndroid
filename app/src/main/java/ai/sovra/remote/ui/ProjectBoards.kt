/*
 * A project's boards, one at a time: their names to switch between, and the tasks of the chosen
 * one under To do, In progress and Done. It opens from the project's page like everything else
 * there, and looks the same with one board and with twenty. What is being written is in the
 * TaskBook, so going back, folding or reading the boards again loses none of it.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.OpeningTask
import ai.sovra.remote.data.TaskBook
import ai.sovra.remote.data.TaskBookState
import ai.sovra.remote.protocol.BoardCard
import ai.sovra.remote.protocol.BoardColumn
import ai.sovra.remote.protocol.BoardSummary
import ai.sovra.remote.protocol.ProjectBoard
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Where a board leads: to a task, and to the name of a board, or of a new one for null. */
internal class BoardWays(val task: (OpeningTask) -> Unit, val name: (BoardSummary?) -> Unit)

@Composable
internal fun ProjectBoards(
    book: TaskBook,
    state: TaskBookState,
    page: ProjectPageState,
    connected: Boolean,
    back: String,
    backIcon: ImageVector,
    close: () -> Unit,
    ways: BoardWays,
    notices: @Composable () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxHeight()) {
    val sideBySide = columnsFit(maxWidth, LocalDensity.current.fontScale)
    val ready = connected && state.ready
    val board = state.board
    var deleting by remember { mutableStateOf<String?>(null) }
    state.boards.firstOrNull { it.id == deleting }?.let { doomed ->
        DeleteBoardDialog(doomed, ready && state.several, dismiss = { deleting = null }) {
            deleting = null
            book.deleteBoard(doomed.id)
        }
    }
    Readable(Modifier.fillMaxHeight(), maxWidth = if (sideBySide) Dp.Infinity else Layout.readable) {
        ProjectColumn(
            header = {
                ProjectHeader("Boards", back, close, backIcon, working = state.reading && state.loaded || state.saving) {
                    IconAction(SovraIcons.Add, "Add task", { ways.task(OpeningTask.New(BoardColumn.ToDo)) }, enabled = ready)
                    MenuButton(
                        ProjectIcons.Dots, if (board == null) "More choices" else "More for the board ${board.name}",
                        listOfNotNull(
                            board?.let { MenuChoice("Name and colour", enabled = ready) { ways.name(it.summary()) } },
                            board?.takeIf { state.several }?.let { MenuChoice("Delete this board", enabled = ready) { deleting = it.id } },
                            MenuChoice("Refresh", enabled = connected && !state.reading) { book.refresh() },
                        ),
                    )
                }
                notices()
            },
        ) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = page.boardScroll, contentPadding = PaddingValues(bottom = Space.large)) {
                if (!state.loaded || board == null) item(key = "waiting") {
                    val why = state.listProblem
                    if (why != null) Retry(why, !connected || state.reading) { book.refresh() } else ProjectWaiting("Loading boards…")
                } else board(book, state, board, page, connected, sideBySide, ways)
            }
        }
    }
}

private fun LazyListScope.board(
    book: TaskBook, state: TaskBookState, board: ProjectBoard, page: ProjectPageState, connected: Boolean, sideBySide: Boolean, ways: BoardWays,
) {
    val ready = connected && state.ready
    val add = { column: BoardColumn -> ways.task(OpeningTask.New(column)) }
    val row: @Composable (BoardCard) -> Unit = { card -> BoardTask(card, board, book, state, ready, ways) }
    item(key = "boards") {
        BoardNames(
            state.boards, board.id, most = state.maxBoards.takeIf { state.full }, ready, new = { ways.name(null) },
            choose = {
                book.choose(it)
                page.boardScroll.requestScrollToItem(0)
            },
        )
    }
    boardProgress(board)?.let { item(key = "progress") { Progress(it, board.doneCount.toFloat() / board.activeCount) } }
    val unsaved = state.task?.takeIf { state.isWriting(OpeningTask.New(it.column)) }
    if (unsaved != null) item(key = "own-task") {
        ProjectRow(
            unsavedTaskTitle(unsaved), "Not saved yet", SovraIcons.Compose, hint = "Go back to what you were writing",
            subtitleTone = TextTone.Warning,
        ) { add(unsaved.column) }
    }
    val naming = state.naming?.takeIf { it.holdsUnsaved }
    if (naming != null) item(key = "own-board") {
        ProjectRow(
            unsavedBoardName(naming), "Not saved yet", SovraIcons.Compose, hint = "Go back to the board you were naming",
            subtitleTone = TextTone.Warning,
        ) { ways.name(naming.board) }
    }
    when {
        board.activeCount == 0 -> item(key = "none") {
            Column(Modifier.padding(top = Space.small)) {
                ProjectHint(emptyBoard(board.name))
                if (unsaved == null) SButton("Add task", { add(BoardColumn.ToDo) }, compact = true, variant = ButtonVariant.Ghost, enabled = ready)
            }
        }
        sideBySide -> item(key = "columns") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.large)) {
                BoardColumn.entries.forEach { column ->
                    val cards = board.cardsIn(column)
                    Column(Modifier.weight(1f)) {
                        ColumnTitle(column, cards.size, ready) { add(column) }
                        if (cards.isEmpty()) ProjectHint("No tasks here.")
                        cards.forEach { row(it) }
                    }
                }
            }
        }
        else -> BoardColumn.entries.forEach { column ->
            val cards = board.cardsIn(column)
            item(key = "column-${column.name}") { ColumnTitle(column, cards.size, ready) { add(column) } }
            if (cards.isEmpty()) item(key = "none-${column.name}") { ProjectHint("No tasks here.") }
            items(cards, key = { "task-${it.id}" }) { row(it) }
        }
    }
    val archived = board.archivedCards
    if (archived.isEmpty()) return
    item(key = "archived") {
        SwitchRow("Show archived tasks (${archived.size})", page.showArchived, Modifier.padding(horizontal = Space.small)) { page.showArchived = it }
    }
    if (page.showArchived) items(archived, key = { "archived-${it.id}" }) { card ->
        val writing = state.isWriting(OpeningTask.Saved(card.id))
        ProjectRow(
            card.title, if (writing) "Not saved yet" else boardTaskState(card), ProjectIcons.Tasks, hint = "Open this task to restore it",
            subtitleTone = if (writing) TextTone.Warning else TextTone.Secondary, nameLines = 2,
        ) { ways.task(OpeningTask.Saved(card.id)) }
    }
}

/** How far the board is, in words and as a thin line. */
@Composable
private fun Progress(words: String, done: Float) = Column(
    Modifier.fillMaxWidth().padding(horizontal = Space.small, vertical = Space.small), verticalArrangement = Arrangement.spacedBy(Space.snug),
) {
    val p = LocalPalette.current
    SText(words, style = Type.caption, tone = TextTone.Secondary)
    LinearProgressIndicator(
        progress = { done }, Modifier.fillMaxWidth().clearAndSetSemantics {},
        color = p.ring, trackColor = p.surfaceContainerHigh, drawStopIndicator = {},
    )
}

@Composable
private fun ColumnTitle(column: BoardColumn, count: Int, ready: Boolean, add: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = Space.small, top = Space.small), verticalAlignment = Alignment.CenterVertically,
) {
    Row(
        Modifier.weight(1f).clearAndSetSemantics {
            contentDescription = "${column.label}, ${counted(count, "task")}"
            heading()
        },
        horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically,
    ) {
        SText(column.label, Modifier.weight(1f, fill = false), style = Type.sectionTitle)
        SText("$count", tone = TextTone.Secondary)
    }
    IconAction(SovraIcons.Add, "Add a task to ${column.label}", add, enabled = ready, tint = LocalPalette.current.secondaryText)
}

@Composable
private fun BoardTask(card: BoardCard, board: ProjectBoard, book: TaskBook, state: TaskBookState, ready: Boolean, ways: BoardWays) {
    val wanted = OpeningTask.Saved(card.id)
    val writing = state.isWriting(wanted)
    val done = card.column == BoardColumn.Done
    TaskRow(
        card, if (writing) "Not saved yet" else boardTaskState(card), ready,
        stateTone = if (writing) TextTone.Warning else TextTone.Secondary,
        choices = BoardColumn.entries.filter { it != card.column }.map { column ->
            MenuChoice("Move to ${column.label}", enabled = ready) { book.move(board.id, card.id, column) }
        } + MenuChoice("Archive", ARCHIVED_COME_BACK, enabled = ready) { book.archive(board.id, card.id, true) },
        others = state.boards.filter { it.id != board.id }.map { other ->
            MenuChoice(other.name, enabled = ready, dot = LocalPalette.current.boardTone(other.colorIndex)) { book.moveToBoard(board.id, card.id, other.id) }
        },
        tick = { book.move(board.id, card.id, if (done) BoardColumn.ToDo else BoardColumn.Done) },
        open = { ways.task(wanted) },
    )
}

/**
 * A task without a box: a ring that ticks it off, and its name with its number and the first lines
 * of its details, which open it. Holding them down offers what the open task has too.
 *
 * @param state when it is due, or that it is not saved.
 * @param choices what holding it down offers, and [others] the boards behind "Move to another board".
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskRow(
    card: BoardCard,
    state: String,
    ready: Boolean,
    stateTone: TextTone = TextTone.Secondary,
    choices: List<MenuChoice> = emptyList(),
    others: List<MenuChoice> = emptyList(),
    tick: () -> Unit,
    open: () -> Unit,
) {
    val p = LocalPalette.current
    val done = card.column == BoardColumn.Done
    val lines = if (LocalDensity.current.fontScale >= 1.5f) 4 else 2
    val details = remember(card.details) { detailLines(card) }
    var menu by remember { mutableStateOf(false) }
    var boards by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control + Space.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconAction(
            if (done) ProjectIcons.Ticked else ProjectIcons.Ring, "Mark ${card.title} as ${if (done) "not done" else "done"}", tick,
            enabled = ready, tint = if (done) p.link else p.secondaryText,
        )
        Box(Modifier.weight(1f)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Layout.control + Space.small)
                    .clip(RoundedCornerShape(Radius.control))
                    .combinedClickable(
                        role = Role.Button, onClickLabel = "Open this task", onClick = open,
                        onLongClickLabel = "More choices".takeIf { choices.isNotEmpty() },
                        onLongClick = if (choices.isEmpty()) null else ({ menu = true }),
                    )
                    .padding(horizontal = Space.small, vertical = Space.snug),
                verticalArrangement = Arrangement.spacedBy(Space.hair, Alignment.CenterVertically),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    SText(
                        card.title, Modifier.weight(1f).alignByBaseline(), maxLines = lines, tone = if (done) TextTone.Secondary else TextTone.Primary,
                        style = Type.body.copy(fontWeight = FontWeight.Medium),
                    )
                    // Its number is what a chat calls it by.
                    SText("#${card.id}", Modifier.alignByBaseline(), style = Type.caption, tone = TextTone.Secondary, maxLines = 1)
                }
                if (state.isNotEmpty()) SText(state, style = Type.caption, tone = stateTone, maxLines = lines)
                if (details.isNotEmpty()) SText(details, style = Type.caption, tone = TextTone.Secondary, maxLines = 3)
            }
            ChoiceMenu(
                menu, { menu = false; boards = false },
                when {
                    boards -> others
                    others.isEmpty() -> choices
                    else -> choices.dropLast(1) + MenuChoice("Move to another board", leads = true) { boards = true } + choices.last()
                },
            )
        }
    }
}

/**
 * The project's boards by name, each with how many tasks are left on it, and the way to another one
 * where they end. The dot is the board's colour, and says nothing else.
 *
 * @param most how many boards a project can have, when it has them all.
 */
@Composable
private fun BoardNames(
    boards: List<ProjectBoard>, chosen: String, most: Int?, ready: Boolean, new: () -> Unit, choose: (String) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val p = LocalPalette.current
    val widest = maxWidth * 0.8f
    val scroll = rememberLazyListState()
    // A new one is the last, which may be out of sight.
    LaunchedEffect(chosen, boards.size) { scroll.animateScrollToItem(boards.indexOfFirst { it.id == chosen }.coerceAtLeast(0)) }
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), state = scroll, verticalAlignment = Alignment.CenterVertically) {
        items(boards, key = { it.id }) { board ->
            val shown = board.id == chosen
            Row(
                Modifier
                    .heightIn(min = Layout.control)
                    .widthIn(max = widest)
                    .clip(RoundedCornerShape(Radius.field))
                    .background(if (shown) p.selection else Color.Transparent)
                    .selectable(shown, role = Role.Tab) { choose(board.id) }
                    .semantics { contentDescription = boardAloud(board) }
                    .padding(horizontal = 14.dp, vertical = Space.snug),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                BoardDot(board.colorIndex)
                // The one that is shown is said in full: nothing else on the page does.
                SText(
                    board.name, Modifier.weight(1f, fill = false), style = Type.label, tone = if (shown) TextTone.Primary else TextTone.Secondary,
                    maxLines = if (shown) Int.MAX_VALUE else 2,
                )
                if (board.left > 0) SText("${board.left}", style = Type.label, tone = TextTone.Secondary, maxLines = 1)
            }
        }
        item(key = "new-board") {
            val enabled = ready && most == null
            Row(
                Modifier
                    .heightIn(min = Layout.control)
                    .clip(RoundedCornerShape(Radius.field))
                    .clickable(enabled = enabled, role = Role.Button, onClick = new)
                    .semantics { contentDescription = newBoardAloud(most) }
                    .alpha(if (enabled) 1f else WAITING)
                    .padding(horizontal = 14.dp, vertical = Space.snug),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SIcon(SovraIcons.Add, null, tint = p.secondaryText, size = 16.dp)
                SText("New board", style = Type.label, tone = TextTone.Secondary)
                if (most != null) SText("Up to $most", style = Type.caption, tone = TextTone.Secondary)
            }
        }
    }
}

@Composable
internal fun BoardDot(colorIndex: Int) = Box(Modifier.size(10.dp).clip(CircleShape).background(LocalPalette.current.boardTone(colorIndex)))

/**
 * Which board something goes to: its dot and its name, which open the list of them.
 *
 * @param label what it is chosen for, in front of the name.
 */
@Composable
internal fun BoardChoice(label: String, boards: List<BoardSummary>, chosen: BoardSummary, enabled: Boolean, choose: (String) -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .heightIn(min = Layout.control)
                .clip(RoundedCornerShape(Radius.field))
                .combinedClickable(enabled = enabled, role = Role.DropdownList, onClickLabel = "Choose another board") { open = true }
                .semantics(mergeDescendants = true) { contentDescription = "$label ${chosen.name}" }
                .alpha(if (enabled) 1f else WAITING)
                .padding(horizontal = Space.small),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SText(label, tone = TextTone.Secondary)
            BoardDot(chosen.colorIndex)
            SText(chosen.name, Modifier.weight(1f, fill = false), style = Type.label, tone = if (enabled) TextTone.Link else TextTone.Secondary, maxLines = 3)
            SIcon(ProjectIcons.Down, null, tint = if (enabled) p.link else p.secondaryText, size = 16.dp)
        }
        ChoiceMenu(open, { open = false }, boards.map { board ->
            MenuChoice(board.name, dot = p.boardTone(board.colorIndex), chosen = board.id == chosen.id) { choose(board.id) }
        })
    }
}

/** The second press before a board goes, with what goes with it. */
@Composable
private fun DeleteBoardDialog(board: ProjectBoard, ready: Boolean, dismiss: () -> Unit, delete: () -> Unit) = ProjectQuestionDialog(
    "Delete board “${board.name}”?", deleteWords(board), dismiss,
) {
    SButton("Cancel", dismiss)
    SButton("Delete board", delete, variant = ButtonVariant.Danger, enabled = ready)
}
