package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.BOARD_COLOR_COUNT
import ai.sovra.remote.protocol.BoardAction
import ai.sovra.remote.protocol.BoardCard
import ai.sovra.remote.protocol.BoardColumn
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.MAX_BOARD_NAME
import ai.sovra.remote.protocol.MAX_CARD_DETAILS
import ai.sovra.remote.protocol.MAX_CARD_TITLE
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.ProjectBoard
import ai.sovra.remote.protocol.ProjectBoardsSnapshot
import ai.sovra.remote.protocol.slugifyBoardId
import ai.sovra.remote.protocol.validateBoardName
import ai.sovra.remote.protocol.validateBoardReminder
import ai.sovra.remote.protocol.validateCardWords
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private fun isRevisionConflict(code: ErrorCode, message: String): Boolean =
    code == ErrorCode.StaleObservation ||
        message.contains("changed", ignoreCase = true) ||
        message.contains("revision", ignoreCase = true) ||
        message.contains("stale", ignoreCase = true)

private sealed interface BoardDialog {
    data object NewBoard : BoardDialog
    data class RenameBoard(val board: ProjectBoard) : BoardDialog
    data class DeleteBoard(val board: ProjectBoard, val confirmedOnce: Boolean = false) : BoardDialog
    data class AddCard(val board: ProjectBoard, val column: BoardColumn) : BoardDialog
    data class EditCard(val board: ProjectBoard, val card: BoardCard) : BoardDialog
}

@Composable
internal fun ProjectBoardsPane(
    store: RemoteStore,
    project: LibraryProject,
    disabled: Boolean,
) {
    val palette = LocalPalette.current
    var refreshKey by remember(project.id) { mutableIntStateOf(0) }
    var snapshot by remember(project.id) { mutableStateOf<ProjectBoardsSnapshot?>(null) }
    var selectedBoardId by remember(project.id) { mutableStateOf<String?>(null) }
    var showArchived by remember(project.id) { mutableStateOf(false) }
    var loading by remember(project.id) { mutableStateOf(true) }
    var mutating by remember(project.id) { mutableStateOf(false) }
    var error by remember(project.id) { mutableStateOf<String?>(null) }
    var staleMessage by remember(project.id) { mutableStateOf<String?>(null) }
    var notice by remember(project.id) { mutableStateOf<String?>(null) }
    var dialog by remember(project.id) { mutableStateOf<BoardDialog?>(null) }

    LaunchedEffect(project.id, refreshKey) {
        loading = true
        error = null
        when (val result = store.projectBoards(project.id)) {
            is Outcome.Ok -> {
                snapshot = result.value
                staleMessage = null
                if (selectedBoardId == null || result.value.boards.none { it.id == selectedBoardId }) {
                    selectedBoardId = result.value.boards.firstOrNull()?.id
                }
            }
            is Outcome.Failed -> {
                error = result.message
            }
        }
        loading = false
    }

    val applyAction: (BoardAction, String?, String?) -> Unit = { action, selectAfter, successText ->
        if (!mutating && !disabled) {
            mutating = true
            error = null
            notice = null
            store.launch {
                try {
                    when (val result = store.mutateProjectBoard(project.id, action)) {
                        is Outcome.Ok -> {
                            snapshot = result.value
                            staleMessage = null
                            dialog = null
                            val desired = selectAfter ?: selectedBoardId
                            selectedBoardId = desired?.takeIf { id -> result.value.boards.any { it.id == id } }
                                ?: result.value.boards.firstOrNull()?.id
                            notice = successText
                        }
                        is Outcome.Failed -> {
                            if (isRevisionConflict(result.code, result.message)) {
                                staleMessage = "This board changed on your computer. Refresh to load the latest cards."
                                dialog = null
                            } else {
                                error = result.message
                            }
                        }
                    }
                } finally {
                    mutating = false
                }
            }
        }
    }

    val currentSnapshot = snapshot
    val activeBoard = currentSnapshot?.boards?.firstOrNull { it.id == selectedBoardId }
        ?: currentSnapshot?.boards?.firstOrNull()
    val busy = loading || mutating

    when (val activeDialog = dialog) {
        BoardDialog.NewBoard -> if (currentSnapshot != null) {
            BoardNameDialog(
                title = "New board",
                confirmLabel = "Create board",
                initialName = "",
                initialColorIndex = currentSnapshot.boards.size % BOARD_COLOR_COUNT,
                busy = mutating,
                onDismiss = { if (!mutating) dialog = null },
                onConfirm = { name, colorIndex ->
                    val existing = currentSnapshot.boards.mapTo(mutableSetOf()) { it.id }
                    val newId = slugifyBoardId(name, existing)
                    applyAction(
                        BoardAction.CreateBoard(boardId = newId, name = name.trim(), colorIndex = colorIndex),
                        newId,
                        "Created board “${name.trim()}”.",
                    )
                },
            )
        }
        is BoardDialog.RenameBoard -> {
            BoardNameDialog(
                title = "Rename board",
                confirmLabel = "Save board",
                initialName = activeDialog.board.name,
                initialColorIndex = activeDialog.board.colorIndex,
                busy = mutating,
                onDismiss = { if (!mutating) dialog = null },
                onConfirm = { name, colorIndex ->
                    applyAction(
                        BoardAction.RenameBoard(
                            boardId = activeDialog.board.id,
                            name = name.trim(),
                            colorIndex = colorIndex,
                        ),
                        activeDialog.board.id,
                        "Updated board “${name.trim()}”.",
                    )
                },
            )
        }
        is BoardDialog.DeleteBoard -> {
            DeleteBoardDialog(
                board = activeDialog.board,
                confirmedOnce = activeDialog.confirmedOnce,
                busy = mutating,
                onAdvance = { dialog = activeDialog.copy(confirmedOnce = true) },
                onDismiss = { if (!mutating) dialog = null },
                onDelete = {
                    val fallbackId = currentSnapshot?.boards?.firstOrNull { it.id != activeDialog.board.id }?.id
                    applyAction(
                        BoardAction.DeleteBoard(activeDialog.board.id),
                        fallbackId,
                        "Deleted board “${activeDialog.board.name}”.",
                    )
                },
            )
        }
        is BoardDialog.AddCard -> {
            CardEditorDialog(
                dialogTitle = "New card · ${activeDialog.column.label}",
                confirmLabel = "Add card",
                card = null,
                board = activeDialog.board,
                allBoards = currentSnapshot?.boards.orEmpty(),
                busy = mutating,
                onDismiss = { if (!mutating) dialog = null },
                onSave = { title, details, reminder ->
                    applyAction(
                        BoardAction.AddCard(
                            boardId = activeDialog.board.id,
                            revision = activeDialog.board.revision,
                            title = title.trim(),
                            details = details,
                            column = activeDialog.column,
                            reminder = reminder,
                        ),
                        activeDialog.board.id,
                        "Added card to ${activeDialog.column.label}.",
                    )
                },
                onMoveColumn = {},
                onMoveBoard = { _, _ -> },
                onArchiveToggle = {},
            )
        }
        is BoardDialog.EditCard -> {
            CardEditorDialog(
                dialogTitle = if (activeDialog.card.archived) "Archived card" else "Edit card",
                confirmLabel = "Save card",
                card = activeDialog.card,
                board = activeDialog.board,
                allBoards = currentSnapshot?.boards.orEmpty(),
                busy = mutating,
                onDismiss = { if (!mutating) dialog = null },
                onSave = { title, details, reminder ->
                    applyAction(
                        BoardAction.EditCard(
                            boardId = activeDialog.board.id,
                            revision = activeDialog.board.revision,
                            cardId = activeDialog.card.id,
                            title = title.trim(),
                            details = details,
                            reminder = reminder,
                        ),
                        activeDialog.board.id,
                        "Saved card changes.",
                    )
                },
                onMoveColumn = { column ->
                    applyAction(
                        BoardAction.MoveCard(
                            boardId = activeDialog.board.id,
                            revision = activeDialog.board.revision,
                            cardId = activeDialog.card.id,
                            column = column,
                        ),
                        activeDialog.board.id,
                        "Moved card to ${column.label}.",
                    )
                },
                onMoveBoard = { toBoardId, column ->
                    val targetName = currentSnapshot?.boards?.firstOrNull { it.id == toBoardId }?.name ?: "board"
                    applyAction(
                        BoardAction.MoveCardToBoard(
                            fromBoard = activeDialog.board.id,
                            revision = activeDialog.board.revision,
                            cardId = activeDialog.card.id,
                            toBoard = toBoardId,
                            column = column,
                        ),
                        activeDialog.board.id,
                        "Moved card to $targetName.",
                    )
                },
                onArchiveToggle = { archived ->
                    applyAction(
                        BoardAction.ArchiveCard(
                            boardId = activeDialog.board.id,
                            revision = activeDialog.board.revision,
                            cardId = activeDialog.card.id,
                            archived = archived,
                        ),
                        activeDialog.board.id,
                        if (archived) "Archived card." else "Restored card.",
                    )
                },
            )
        }
        null -> Unit
    }

    Column(Modifier.fillMaxSize().dismissKeyboardOnTap(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        // Top actions row
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SText(
                "Boards",
                Modifier.weight(1f).semantics { heading() },
                style = Type.sectionTitle,
            )
            if (activeBoard != null) {
                ArchivedToggleChip(
                    count = activeBoard.archivedCount,
                    checked = showArchived,
                    enabled = !busy,
                    onToggle = { showArchived = !showArchived },
                )
            }
            if (currentSnapshot != null) {
                SButton(
                    label = "New board",
                    onClick = { dialog = BoardDialog.NewBoard },
                    variant = ButtonVariant.Secondary,
                    compact = true,
                    enabled = !disabled && !busy && currentSnapshot.canCreateBoard,
                    whyNot = if (!currentSnapshot.canCreateBoard) "Maximum of ${currentSnapshot.maxBoards} boards reached." else null,
                )
            }
            IconAction(
                icon = SovraIcons.Refresh,
                label = "Refresh boards",
                onClick = { refreshKey++ },
                enabled = !disabled && !busy,
            )
        }

        // Stale-revision refresh banner
        staleMessage?.let { message ->
            Card(Modifier.fillMaxWidth(), subtle = true) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    SText(
                        message,
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        style = Type.caption,
                        tone = TextTone.Warning,
                    )
                    SButton(
                        label = "Refresh",
                        onClick = { refreshKey++ },
                        variant = ButtonVariant.Primary,
                        compact = true,
                        enabled = !disabled && !loading,
                    )
                }
            }
        }

        error?.let { message ->
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SText(
                    message,
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = Type.caption,
                    tone = TextTone.Danger,
                )
                if (currentSnapshot == null) {
                    SButton("Try again", { refreshKey++ }, compact = true, enabled = !disabled && !loading)
                }
            }
        }

        notice?.let { message ->
            SText(
                message,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = Type.caption,
                tone = TextTone.Success,
            )
        }

        when {
            loading && currentSnapshot == null -> {
                Box(Modifier.fillMaxWidth().padding(vertical = Space.large), contentAlignment = Alignment.Center) {
                    SText("Loading boards…", tone = TextTone.Secondary)
                }
            }
            currentSnapshot == null -> {
                Card(Modifier.fillMaxWidth(), subtle = true) {
                    SText(
                        "Boards couldn’t be loaded right now. Refresh or update Sovra on your computer.",
                        tone = TextTone.Secondary,
                    )
                }
            }
            else -> {
                // Board selector strip
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    currentSnapshot.boards.forEach { board ->
                        val selected = board.id == activeBoard?.id
                        val shape = RoundedCornerShape(Radius.pill)
                        val tone = palette.boardTone(board.colorIndex)
                        Row(
                            Modifier
                                .heightIn(min = Layout.control)
                                .clip(shape)
                                .background(if (selected) palette.selection else palette.surfaceContainerHigh)
                                .border(0.5.dp, if (selected) tone.copy(alpha = 0.65f) else palette.hairline, shape)
                                .clickable(role = Role.Tab, enabled = !mutating) {
                                    selectedBoardId = board.id
                                    notice = null
                                }
                                .semantics {
                                    semanticsSelected = selected
                                    contentDescription = "${board.name}, ${board.activeCount} active cards"
                                }
                                .padding(horizontal = 14.dp, vertical = Space.small),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.snug),
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(tone))
                            SText(
                                board.name,
                                style = Type.label,
                                tone = if (selected) TextTone.Primary else TextTone.Secondary,
                                maxLines = 1,
                            )
                            SText(
                                board.activeCount.toString(),
                                style = Type.caption,
                                tone = TextTone.Muted,
                                maxLines = 1,
                            )
                        }
                    }
                }

                if (activeBoard != null) {
                    val boardTone = palette.boardTone(activeBoard.colorIndex)
                    val activeTotal = activeBoard.activeCount
                    val doneCount = activeBoard.doneCount
                    val progress = if (activeTotal == 0) 0f else (doneCount.toFloat() / activeTotal.toFloat()).coerceIn(0f, 1f)

                    // Active board metadata, rename/delete, and progress bar
                    Card(Modifier.fillMaxWidth(), subtle = true) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.small),
                        ) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(boardTone))
                            Column(Modifier.weight(1f)) {
                                SText(activeBoard.name, style = Type.label, maxLines = 1)
                                SText(
                                    if (activeTotal == 0) "No active cards yet"
                                    else "$doneCount of $activeTotal done",
                                    style = Type.caption,
                                    tone = TextTone.Secondary,
                                )
                            }
                            SButton(
                                label = "Rename",
                                onClick = { dialog = BoardDialog.RenameBoard(activeBoard) },
                                variant = ButtonVariant.Ghost,
                                compact = true,
                                enabled = !disabled && !busy,
                                says = "Rename ${activeBoard.name}",
                            )
                            if (currentSnapshot.boards.size > 1) {
                                SButton(
                                    label = "Delete",
                                    onClick = { dialog = BoardDialog.DeleteBoard(activeBoard) },
                                    variant = ButtonVariant.Danger,
                                    compact = true,
                                    enabled = !disabled && !busy,
                                    says = "Delete ${activeBoard.name}",
                                )
                            }
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(Radius.pill))
                                .semantics {
                                    contentDescription = "$doneCount of $activeTotal active cards done"
                                },
                            color = boardTone,
                            trackColor = palette.surfaceContainerHighest,
                        )
                    }

                    // Responsive Kanban lanes
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val wide = maxWidth >= 680.dp
                        if (wide) {
                            Row(
                                Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.spacedBy(Space.small),
                            ) {
                                BoardColumn.entries.forEach { column ->
                                    KanbanLane(
                                        board = activeBoard,
                                        column = column,
                                        cards = activeBoard.cardsIn(column, includeArchived = showArchived),
                                        canMoveBoards = currentSnapshot.boards.size > 1,
                                        enabled = !disabled && !busy,
                                        onAddCard = { dialog = BoardDialog.AddCard(activeBoard, column) },
                                        onCardClick = { card -> dialog = BoardDialog.EditCard(activeBoard, card) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .verticalScroll(rememberScrollState()),
                                    )
                                }
                            }
                        } else {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(Space.medium),
                            ) {
                                BoardColumn.entries.forEach { column ->
                                    KanbanLane(
                                        board = activeBoard,
                                        column = column,
                                        cards = activeBoard.cardsIn(column, includeArchived = showArchived),
                                        canMoveBoards = currentSnapshot.boards.size > 1,
                                        enabled = !disabled && !busy,
                                        onAddCard = { dialog = BoardDialog.AddCard(activeBoard, column) },
                                        onCardClick = { card -> dialog = BoardDialog.EditCard(activeBoard, card) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                Spacer(Modifier.height(Space.small))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchivedToggleChip(
    count: Int,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(Radius.pill)
    Box(
        Modifier
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(if (checked) palette.selection else palette.surfaceContainerHigh)
            .border(0.5.dp, if (checked) palette.ring.copy(alpha = 0.5f) else palette.hairline, shape)
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onToggle)
            .semantics {
                semanticsSelected = checked
                contentDescription = if (checked) "Hide archived cards ($count)" else "Show archived cards ($count)"
            }
            .padding(horizontal = 12.dp, vertical = Space.small),
        contentAlignment = Alignment.Center,
    ) {
        SText(
            "Archived ($count)",
            style = Type.caption,
            tone = if (checked) TextTone.Link else TextTone.Secondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun KanbanLane(
    board: ProjectBoard,
    column: BoardColumn,
    cards: List<BoardCard>,
    canMoveBoards: Boolean,
    enabled: Boolean,
    onAddCard: () -> Unit,
    onCardClick: (BoardCard) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(Radius.panel)
    val laneAccent = when (column) {
        BoardColumn.ToDo -> palette.mutedText
        BoardColumn.InProgress -> palette.warning
        BoardColumn.Done -> palette.success
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(palette.surfaceContainerLow)
            .border(0.5.dp, palette.hairline, shape)
            .padding(Space.small),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.snug),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(laneAccent))
            SText(
                column.label,
                Modifier.weight(1f).semantics { heading() },
                style = Type.label,
                maxLines = 1,
            )
            SText(
                cards.size.toString(),
                style = Type.caption,
                tone = TextTone.Muted,
            )
            IconAction(
                icon = SovraIcons.Add,
                label = "Add card to ${column.label} on ${board.name}",
                onClick = onAddCard,
                enabled = enabled,
            )
        }

        if (cards.isEmpty()) {
            SText(
                "No cards",
                Modifier.padding(horizontal = Space.small, vertical = Space.snug),
                style = Type.caption,
                tone = TextTone.Muted,
            )
        } else {
            cards.forEach { card ->
                KanbanCardItem(
                    card = card,
                    enabled = enabled,
                    onClick = { onCardClick(card) },
                    showMoveHint = canMoveBoards,
                )
            }
        }
    }
}

@Composable
private fun KanbanCardItem(
    card: BoardCard,
    enabled: Boolean,
    onClick: () -> Unit,
    showMoveHint: Boolean,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    val background = if (card.archived) palette.surfaceContainerHigh.copy(alpha = 0.7f) else palette.surface
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(0.5.dp, palette.hairline, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                val status = if (card.archived) "Archived" else card.column.label
                contentDescription = buildString {
                    append(card.title)
                    append(", ")
                    append(status)
                    card.reminder?.let { append(", reminder ${it.replace('T', ' ')}") }
                    if (showMoveHint) append(". Tap to edit or move.")
                }
            }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        SText(
            card.title,
            style = Type.label,
            tone = if (card.archived) TextTone.Muted else TextTone.Primary,
            maxLines = 3,
        )
        if (card.details.isNotBlank()) {
            SText(
                card.details,
                style = Type.caption,
                tone = TextTone.Secondary,
                maxLines = 3,
            )
        }
        val showReminder = !card.archived && card.column != BoardColumn.Done && card.reminder != null
        if (card.archived || showReminder) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (card.archived) {
                    SText("Archived", style = Type.caption, tone = TextTone.Muted)
                }
                if (showReminder) {
                    SText(
                        "Reminder ${card.reminder!!.replace('T', ' ')}",
                        style = Type.caption,
                        tone = TextTone.Link,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoardNameDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    initialColorIndex: Int,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, Int) -> Unit,
) {
    val palette = LocalPalette.current
    var name by remember { mutableStateOf(initialName) }
    var colorIndex by remember { mutableIntStateOf(initialColorIndex.coerceIn(0, BOARD_COLOR_COUNT - 1)) }
    val problem = remember(name) { validateBoardName(name) }
    val fieldShape = RoundedCornerShape(Radius.button)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { SText(title, style = Type.sectionTitle) },
        text = {
            Column(Modifier.dismissKeyboardOnTap(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                SText("Board name", style = Type.label)
                BasicTextField(
                    value = name,
                    onValueChange = { if (it.codePointCount(0, it.length) <= MAX_BOARD_NAME) name = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Layout.control)
                        .background(palette.surfaceContainerLow, fieldShape)
                        .border(1.dp, palette.controlBorder, fieldShape)
                        .semantics { contentDescription = "Board name" }
                        .padding(12.dp),
                    singleLine = true,
                    enabled = !busy,
                    textStyle = Type.body.copy(color = palette.text),
                    cursorBrush = SolidColor(palette.ring),
                )
                SText("Colour", style = Type.label)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                    verticalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    repeat(BOARD_COLOR_COUNT) { index ->
                        val tone = palette.boardTone(index)
                        val selected = index == colorIndex
                        Box(
                            Modifier
                                .size(Layout.control)
                                .clip(CircleShape)
                                .background(if (selected) tone.copy(alpha = 0.22f) else palette.surfaceContainerHigh)
                                .border(if (selected) 2.dp else 0.5.dp, if (selected) tone else palette.hairline, CircleShape)
                                .clickable(enabled = !busy, role = Role.RadioButton) { colorIndex = index }
                                .semantics {
                                    semanticsSelected = selected
                                    contentDescription = "Board colour ${index + 1}"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(20.dp).clip(CircleShape).background(tone))
                        }
                    }
                }
                if (name.isNotEmpty() && problem != null) {
                    SText(problem, style = Type.caption, tone = TextTone.Warning)
                }
            }
        },
        confirmButton = {
            SButton(
                label = confirmLabel,
                onClick = { onConfirm(name, colorIndex) },
                variant = ButtonVariant.Primary,
                enabled = !busy && problem == null,
                whyNot = problem,
            )
        },
        dismissButton = {
            SButton("Cancel", onDismiss, variant = ButtonVariant.Ghost, enabled = !busy)
        },
    )
}

@Composable
private fun DeleteBoardDialog(
    board: ProjectBoard,
    confirmedOnce: Boolean,
    busy: Boolean,
    onAdvance: () -> Unit,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalPalette.current
    val cardNote = when (val total = board.cards.size) {
        0 -> "This board has no cards."
        1 -> "Its 1 card will be deleted too."
        else -> "All $total cards on this board will be deleted too."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            SText(
                if (confirmedOnce) "Really delete “${board.name}”?" else "Delete “${board.name}”?",
                style = Type.sectionTitle,
            )
        },
        text = {
            SText(
                if (confirmedOnce) "This permanently removes the board and cannot be undone. $cardNote"
                else "$cardNote Move any cards you want to keep before deleting.",
                tone = if (confirmedOnce) TextTone.Danger else TextTone.Secondary,
            )
        },
        confirmButton = {
            SButton(
                label = if (confirmedOnce) "Delete permanently" else "Continue",
                onClick = if (confirmedOnce) onDelete else onAdvance,
                variant = ButtonVariant.Danger,
                enabled = !busy,
            )
        },
        dismissButton = {
            SButton("Cancel", onDismiss, variant = ButtonVariant.Ghost, enabled = !busy)
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardEditorDialog(
    dialogTitle: String,
    confirmLabel: String,
    card: BoardCard?,
    board: ProjectBoard,
    allBoards: List<ProjectBoard>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (title: String, details: String, reminder: String?) -> Unit,
    onMoveColumn: (BoardColumn) -> Unit,
    onMoveBoard: (toBoardId: String, column: BoardColumn) -> Unit,
    onArchiveToggle: (Boolean) -> Unit,
) {
    val palette = LocalPalette.current
    var title by remember { mutableStateOf(card?.title.orEmpty()) }
    var details by remember { mutableStateOf(card?.details.orEmpty()) }
    var reminder by remember { mutableStateOf(card?.reminder.orEmpty()) }
    var showMoveBoard by remember { mutableStateOf(false) }

    val wordsProblem = remember(title, details) { validateCardWords(title, details) }
    val reminderProblem = remember(reminder) { validateBoardReminder(reminder) }
    val problem = wordsProblem ?: reminderProblem
    val fieldShape = RoundedCornerShape(Radius.button)
    val otherBoards = remember(allBoards, board.id) { allBoards.filter { it.id != board.id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { SText(dialogTitle, style = Type.sectionTitle) },
        text = {
            Column(
                Modifier.dismissKeyboardOnTap().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SText("Title", style = Type.label)
                BasicTextField(
                    value = title,
                    onValueChange = { if (it.codePointCount(0, it.length) <= MAX_CARD_TITLE) title = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Layout.control)
                        .background(palette.surfaceContainerLow, fieldShape)
                        .border(1.dp, palette.controlBorder, fieldShape)
                        .semantics { contentDescription = "Card title" }
                        .padding(12.dp),
                    singleLine = true,
                    enabled = !busy,
                    textStyle = Type.body.copy(color = palette.text),
                    cursorBrush = SolidColor(palette.ring),
                )

                SText("Details", style = Type.label)
                BasicTextField(
                    value = details,
                    onValueChange = { if (it.codePointCount(0, it.length) <= MAX_CARD_DETAILS) details = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 84.dp)
                        .background(palette.surfaceContainerLow, fieldShape)
                        .border(1.dp, palette.controlBorder, fieldShape)
                        .semantics { contentDescription = "Card details" }
                        .padding(12.dp),
                    minLines = 3,
                    maxLines = 6,
                    enabled = !busy,
                    textStyle = Type.body.copy(color = palette.text),
                    cursorBrush = SolidColor(palette.ring),
                )

                SText("Reminder (optional, YYYY-MM-DDTHH:MM)", style = Type.label)
                BasicTextField(
                    value = reminder,
                    onValueChange = { if (it.length <= 16) reminder = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Layout.control)
                        .background(palette.surfaceContainerLow, fieldShape)
                        .border(1.dp, palette.controlBorder, fieldShape)
                        .semantics { contentDescription = "Card reminder in YYYY-MM-DDTHH:MM format" }
                        .padding(12.dp),
                    singleLine = true,
                    enabled = !busy,
                    textStyle = Type.body.copy(color = palette.text),
                    cursorBrush = SolidColor(palette.ring),
                )

                if (title.isNotEmpty() && wordsProblem != null) {
                    SText(wordsProblem, style = Type.caption, tone = TextTone.Warning)
                }
                if (reminder.isNotBlank() && reminderProblem != null) {
                    SText(reminderProblem, style = Type.caption, tone = TextTone.Warning)
                }

                if (card != null) {
                    SText("Move column", style = Type.label)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                        verticalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        BoardColumn.entries.forEach { column ->
                            val current = card.column == column
                            SButton(
                                label = column.label,
                                onClick = { if (!current) onMoveColumn(column) },
                                variant = if (current) ButtonVariant.Primary else ButtonVariant.Secondary,
                                compact = true,
                                enabled = !busy && !current,
                                says = "Move card to ${column.label}",
                            )
                        }
                    }

                    if (otherBoards.isNotEmpty()) {
                        SButton(
                            label = if (showMoveBoard) "Hide board picker" else "Move board",
                            onClick = { showMoveBoard = !showMoveBoard },
                            variant = ButtonVariant.Ghost,
                            compact = true,
                            enabled = !busy,
                        )
                        if (showMoveBoard) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(Space.small),
                                verticalArrangement = Arrangement.spacedBy(Space.small),
                            ) {
                                otherBoards.forEach { target ->
                                    val tone = palette.boardTone(target.colorIndex)
                                    val chipShape = RoundedCornerShape(Radius.pill)
                                    Row(
                                        Modifier
                                            .heightIn(min = Layout.control)
                                            .clip(chipShape)
                                            .background(palette.surfaceContainerHigh)
                                            .border(0.5.dp, tone.copy(alpha = 0.5f), chipShape)
                                            .clickable(enabled = !busy, role = Role.Button) {
                                                onMoveBoard(target.id, card.column)
                                            }
                                            .semantics {
                                                contentDescription = "Move card to ${target.name}"
                                            }
                                            .padding(horizontal = 14.dp, vertical = Space.small),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(Space.snug),
                                    ) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
                                        SText(target.name, style = Type.label, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    SButton(
                        label = if (card.archived) "Restore card" else "Archive card",
                        onClick = { onArchiveToggle(!card.archived) },
                        variant = if (card.archived) ButtonVariant.Secondary else ButtonVariant.Danger,
                        compact = true,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    )
                }
            }
        },
        confirmButton = {
            SButton(
                label = confirmLabel,
                onClick = {
                    val cleanReminder = reminder.trim().takeIf { it.isNotEmpty() }
                    onSave(title, details, cleanReminder)
                },
                variant = ButtonVariant.Primary,
                enabled = !busy && problem == null,
                whyNot = problem,
            )
        },
        dismissButton = {
            SButton("Cancel", onDismiss, variant = ButtonVariant.Ghost, enabled = !busy)
        },
    )
}
