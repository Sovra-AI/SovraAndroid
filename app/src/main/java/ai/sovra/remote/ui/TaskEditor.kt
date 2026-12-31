/*
 * One task to read and change, or a new one, and the name and colour of a board. They open over
 * a board or the project's page. The words are in the TaskBook: "Keep for later" leaves them
 * there, and a row leads back to them.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.TaskBook
import ai.sovra.remote.data.TaskBookState
import ai.sovra.remote.data.TaskDraft
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.reminderText
import ai.sovra.remote.data.reminderTime
import ai.sovra.remote.protocol.BOARD_COLOR_COUNT
import ai.sovra.remote.protocol.BoardCard
import ai.sovra.remote.protocol.BoardColumn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The colours a board can have, in the order of the computer. Said in words as well: nobody has to tell the dots apart. */
internal val BOARD_COLOURS = listOf("Violet", "Blue", "Green", "Amber", "Pink", "Teal")

/**
 * @param leave the task is not shown any more. Unsaved words have been kept or dropped by then.
 */
@Composable
internal fun TaskEditor(
    book: TaskBook,
    state: TaskBookState,
    connected: Boolean,
    back: String,
    backIcon: ImageVector,
    leave: () -> Unit,
    notices: @Composable () -> Unit,
) {
    val draft = state.task ?: return
    val saving = state.savingTask
    var leaving by remember { mutableStateOf(false) }
    var replacing by remember { mutableStateOf(false) }
    val close = {
        book.endTask()
        leave()
    }
    val goBack = { if (draft.holdsUnsaved) leaving = true else close() }
    BackHandler { if (!saving) goBack() }
    if (leaving) DiscardDialog(
        null, dismiss = { leaving = false }, keep = { leaving = false },
        discard = {
            leaving = false
            book.discardTask()
            leave()
        },
        later = {
            leaving = false
            leave()
        },
        busy = saving,
    )
    if (replacing) ProjectQuestionDialog("Replace your draft with the saved copy?", null, { replacing = false }) {
        SButton("Keep writing", { replacing = false })
        SButton("Use saved copy", { replacing = false; book.resolveTask(keepDraft = false) }, variant = ButtonVariant.Danger)
    }
    ProjectColumn(
        header = {
            ProjectHeader(if (draft.saved == null) "New task" else "Task", back, goBack, backIcon, backEnabled = !saving, working = saving || state.reading)
            notices()
        },
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Space.large),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            // A save nobody answered is looked up first. Until then its words are what may be on the computer.
            val open = !saving && draft.sent == null && draft.saved?.archived != true
            TaskText(draft, open) { edit -> book.write(edit) }
            Reminder(draft, open) { edit -> book.write(edit) }
            TaskPlace(state, draft, open) { edit -> book.write(edit) }
            val theirs = draft.theirs
            if (theirs != null) Compare(theirs, keep = { book.resolveTask(keepDraft = true) }, replace = { replacing = true })
            else {
                when {
                    draft.saved?.archived == true -> ProjectNote(
                        Tone.Info, if (draft.holdsUnsaved) "This task is archived. Restore it to save your words." else "This task is archived. Restore it to change it.",
                    )
                    draft.holdsUnsaved -> draft.problem?.let { ProjectNote(Tone.Warning, it) }
                }
                LastProblem(book, state, connected)
                TaskButtons(book, state, draft, connected)
            }
        }
    }
}

@Composable
private fun TaskText(draft: TaskDraft, enabled: Boolean, write: ((TaskDraft) -> TaskDraft) -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    // A new one is ready to type.
    LaunchedEffect(Unit) { if (draft.saved == null && draft.title.isEmpty() && enabled) focus.requestFocus() }
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        WritingBox(
            draft.title, { title -> write { it.copy(title = title) } }, "What needs to happen?", "Title", enabled = enabled,
            modifier = Modifier.focusRequester(focus), style = Type.sectionTitle, oneLine = true,
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        )
        WritingBox(
            draft.details, { details -> write { it.copy(details = details) } }, "Details (optional)", "Details, optional", enabled = enabled,
            minLines = 3, maxLines = 10, keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            onDone = { keyboard.clearFocus() },
        )
    }
}

/** The computer keeps a day and a time and no zone, so they are chosen and shown exactly as they are. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reminder(draft: TaskDraft, enabled: Boolean, write: ((TaskDraft) -> TaskDraft) -> Unit) {
    var day by remember { mutableStateOf(false) }
    var clock by remember { mutableStateOf(false) }
    val time = reminderTime(draft.reminder)
    Column(Modifier.padding(horizontal = Space.small)) {
        SwitchRow("Remind me", draft.reminder != null, enabled = enabled) { on -> write { it.remind(on) } }
        if (time == null) SText("No reminder", style = Type.caption, tone = TextTone.Secondary)
        else {
            val date = DateTimeFormatter.ofPattern("EEE, d MMM uuuu").format(time)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                SButton(date, { day = true }, enabled = enabled, says = "Day: $date", hint = "Choose another day")
                SButton(clockWords(time), { clock = true }, enabled = enabled, says = "Time: ${clockWords(time)}", hint = "Choose another time")
            }
            SText("In your computer’s time zone.", Modifier.padding(top = Space.compact), style = Type.caption, tone = TextTone.Secondary)
        }
    }
    if (time != null && day) DayDialog(time.toLocalDate(), { day = false }) {
        day = false
        write { draft -> draft.copy(reminder = reminderText(LocalDateTime.of(it, time.toLocalTime()))) }
    }
    if (time != null && clock) ClockDialog(time.toLocalTime(), { clock = false }) {
        clock = false
        write { draft -> draft.copy(reminder = reminderText(LocalDateTime.of(time.toLocalDate(), it))) }
    }
}

/** A month to pick from, or a box for the date where there is no room for one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayDialog(day: LocalDate, dismiss: () -> Unit, choose: (LocalDate) -> Unit) {
    val roomy = roomForPicker()
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        yearRange = minOf(day.year, LocalDate.now().year)..2100,
        initialDisplayMode = if (roomy) DisplayMode.Picker else DisplayMode.Input,
    )
    DatePickerDialog(
        onDismissRequest = dismiss,
        confirmButton = {
            SButton(
                "Choose", { picker.selectedDateMillis?.let { choose(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()) } },
                variant = ButtonVariant.Ghost, enabled = picker.selectedDateMillis != null,
            )
        },
        dismissButton = { SButton("Cancel", dismiss, variant = ButtonVariant.Ghost) },
    ) {
        DatePicker(
            picker, Modifier.verticalScroll(rememberScrollState()), showModeToggle = roomy,
            title = { SText("Day of the reminder", Modifier.padding(start = Space.large, end = Space.medium, top = Space.large), style = Type.sectionTitle) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClockDialog(time: LocalTime, dismiss: () -> Unit, choose: (LocalTime) -> Unit) {
    val picker = rememberTimePickerState(time.hour, time.minute, android.text.format.DateFormat.is24HourFormat(LocalContext.current))
    val roomy = roomForPicker()
    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = LocalPalette.current.surface,
        title = { SText("Time of the reminder", style = Type.sectionTitle) },
        text = {
            Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                if (roomy) TimePicker(picker) else TimeInput(picker)
            }
        },
        confirmButton = { SButton("Choose", { choose(LocalTime.of(picker.hour, picker.minute)) }, variant = ButtonVariant.Ghost) },
        dismissButton = { SButton("Cancel", dismiss, variant = ButtonVariant.Ghost) },
    )
}

/** Whether a whole month or a clock face fits a dialog in this window. */
@Composable
private fun roomForPicker(): Boolean = LocalConfiguration.current.screenHeightDp >= 600 && LocalDensity.current.fontScale < 1.5f

@Composable
private fun TaskPlace(state: TaskBookState, draft: TaskDraft, enabled: Boolean, write: ((TaskDraft) -> TaskDraft) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        SText("Where it stands", Modifier.padding(horizontal = Space.small), style = Type.label)
        Segmented(
            BoardColumn.entries.map { it.label }, draft.column.ordinal,
            { index -> write { it.copy(column = BoardColumn.entries[index]) } }, enabled = enabled,
        )
        val board = state.boards.firstOrNull { it.id == draft.board }
        if (state.several && board != null) BoardChoice("Board:", state.boards.map { it.summary() }, board.summary(), enabled) { id ->
            write { it.copy(board = id) }
        }
    }

/** Why the last change was not done. It is brought into sight, as the button that was pressed may be far below. */
@Composable
private fun LastProblem(book: TaskBook, state: TaskBookState, connected: Boolean) {
    val problem = state.problem
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(problem) { if (problem != null) place.bringIntoView() }
    when {
        problem != null -> ProjectNote(
            if (state.needsRefresh) Tone.Warning else Tone.Danger, problem, Modifier.bringIntoViewRequester(place),
            action = "Check again".takeIf { state.needsRefresh }, enabled = connected && !state.reading, onAction = book::refresh,
        )
        !connected -> ProjectNote(Tone.Warning, "Reconnect to save. Your words are still here.")
    }
}

@Composable
private fun TaskButtons(book: TaskBook, state: TaskBookState, draft: TaskDraft, connected: Boolean) {
    val keyboard = LocalFocusManager.current
    val saved = draft.saved
    val board = draft.savedBoard
    val ready = connected && state.ready
    if (saved != null && board != null && saved.archived) {
        SButton("Restore task", { book.archive(board, saved.id, false) }, Modifier.fillMaxWidth(), ButtonVariant.Primary, enabled = ready)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SButton(
            if (state.savingTask) "Saving…" else if (saved == null) "Add task" else "Save task",
            {
                keyboard.clearFocus()
                book.saveTask()
            },
            Modifier.fillMaxWidth(), ButtonVariant.Primary, enabled = connected && state.canSaveTask, whyNot = draft.problem,
        )
        if (saved != null && board != null && !draft.holdsUnsaved) Column {
            SButton("Archive task", { book.archive(board, saved.id, true) }, Modifier.fillMaxWidth(), ButtonVariant.Ghost, enabled = ready)
            SText(ARCHIVED_COME_BACK, Modifier.fillMaxWidth(), style = Type.caption.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary)
        }
    }
}

/** Both sides changed the same words. Nothing is dropped before the person has seen both. */
@Composable
private fun Compare(theirs: BoardCard, keep: () -> Unit, replace: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
    ProjectNote(Tone.Warning, "Someone changed this task. Compare the saved copy below with your writing.")
    SText("Saved on your computer", Modifier.padding(horizontal = Space.small).semantics { heading() }, style = Type.sectionTitle)
    SelectionContainer {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.small), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            SText(theirs.title, style = Type.label)
            if (theirs.details.isNotBlank()) SText(theirs.details)
            SText(taskWhen(theirs.reminder) ?: "No reminder", style = Type.caption, tone = TextTone.Secondary)
        }
    }
    SButton("Keep editing my version", keep, Modifier.fillMaxWidth(), ButtonVariant.Primary)
    SButton("Use saved copy", replace, Modifier.fillMaxWidth(), ButtonVariant.Ghost)
}

/** The name and the colour of a board, new or not. They stay here until the computer has them. */
@Composable
internal fun BoardNameForm(
    book: TaskBook,
    state: TaskBookState,
    connected: Boolean,
    back: String,
    backIcon: ImageVector,
    leave: () -> Unit,
    notices: @Composable () -> Unit,
) {
    val draft = state.naming ?: return
    val saving = state.savingName
    val open = !saving && draft.sent == null
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    var leaving by remember { mutableStateOf(false) }
    val drop = {
        book.discardName()
        leave()
    }
    val goBack = { if (draft.holdsUnsaved) leaving = true else drop() }
    val save = {
        keyboard.clearFocus()
        book.saveName()
    }
    BackHandler { if (!saving) goBack() }
    if (leaving) DiscardDialog(
        null, dismiss = { leaving = false }, keep = { leaving = false }, discard = { leaving = false; drop() },
        later = {
            leaving = false
            leave()
        },
        busy = saving,
    )
    LaunchedEffect(Unit) { if (draft.board == null && draft.name.isEmpty() && open) focus.requestFocus() }
    ProjectColumn(
        header = {
            ProjectHeader(if (draft.board == null) "New board" else "Name and colour", back, goBack, backIcon, backEnabled = !saving, working = saving || state.reading)
            notices()
        },
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Space.large),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            WritingBox(
                draft.name, { book.writeName(name = it) }, "Board name", "Board name", enabled = open,
                modifier = Modifier.focusRequester(focus), style = Type.sectionTitle, oneLine = true,
                keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                onDone = { keyboard.clearFocus() },
            )
            BoardColours(draft.colorIndex, open) { book.writeName(colorIndex = it) }
            if (draft.name.isNotEmpty()) draft.problem?.let { ProjectNote(Tone.Warning, it) }
            if (draft.board == null && state.full && !saving) ProjectNote(Tone.Warning, "A project can have up to ${state.maxBoards} boards.")
            LastProblem(book, state, connected)
            SButton(
                if (saving) "Saving…" else if (draft.board == null) "Create board" else "Save changes",
                save, Modifier.fillMaxWidth(), ButtonVariant.Primary, enabled = connected && state.canSaveName, whyNot = draft.problem,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoardColours(chosen: Int, enabled: Boolean, choose: (Int) -> Unit) = Column {
    val p = LocalPalette.current
    SText("Colour: ${BOARD_COLOURS[chosen.mod(BOARD_COLOR_COUNT)]}", Modifier.padding(horizontal = Space.small), style = Type.label)
    FlowRow(Modifier.selectableGroup().alpha(if (enabled) 1f else WAITING)) {
        BOARD_COLOURS.forEachIndexed { index, name ->
            val selected = chosen.mod(BOARD_COLOR_COUNT) == index
            Box(
                Modifier
                    .size(Layout.control)
                    .clip(CircleShape)
                    .selectable(selected, enabled = enabled, role = Role.RadioButton) { choose(index) }
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(30.dp).clip(CircleShape).background(p.boardTone(index)), contentAlignment = Alignment.Center) {
                    if (selected) SIcon(SovraIcons.Check, null, tint = p.canvas, size = 18.dp)
                }
            }
        }
    }
}
