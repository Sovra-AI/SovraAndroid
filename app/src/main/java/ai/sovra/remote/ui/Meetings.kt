package ai.sovra.remote.ui

import ai.sovra.remote.data.MeetingNotebook
import ai.sovra.remote.data.NotebookState
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.MeetingDraft
import ai.sovra.remote.protocol.MeetingList
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

private fun whenSaved(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

/** Meetings by themselves, opened from More: the projects, one project's meetings, then one meeting. */
@Composable
internal fun Meetings(book: MeetingNotebook, page: NotebookState, connected: Boolean) {
    val list = page.list
    if (page.draft != null) {
        MeetingEditor(book, page, connected, back = "Back to meetings", onClosed = {})
        return
    }
    BackHandler { if (!page.busy) book.back() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        ProjectHeader(
            "Meetings", back = if (list != null) "Back to projects" else "Back to More", onBack = book::back,
            backEnabled = !page.busy, working = page.busy && (list != null || page.projects.isNotEmpty()),
        ) {
            IconAction(SovraIcons.Refresh, "Refresh meetings", book::refresh, enabled = connected && !page.busy)
        }
        if (list != null) key(list.project) {
            ProjectSectionTitle(list.name)
            // The rows that are left stay readable under the reason.
            MeetingRows(
                list, page.busy, connected, problem = page.error, retry = book::refresh, scroll = rememberLazyListState(), main = true,
                create = book::create, open = book::read,
            )
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = Space.medium)) {
            if (page.projectName == null && page.projects.isNotEmpty()) item(key = "title") { ProjectSectionTitle("Choose a project") }
            page.error?.let { item(key = "problem") { Retry(it, !connected || page.busy, book::refresh) } }
            if (page.projects.isEmpty()) {
                if (page.busy) item(key = "waiting") { ProjectWaiting("Loading…") }
                else if (page.error == null) item(key = "none") {
                    ProjectHint("Create a project in Sovra on your computer, then refresh here.")
                }
            }
            items(page.projects, key = { "project-${it.id}" }) {
                ProjectRow(it.name, counted(it.count, "meeting"), SovraIcons.Folder, enabled = connected && !page.busy, hint = "Show its meetings") {
                    book.choose(it.id)
                }
            }
        }
    }
}

/**
 * One project's meetings and the way to a new one.
 *
 * @param list null until the computer sent it.
 * @param main the new meeting is the main thing to do here, not a second one beside another.
 * @param unsaved the title of this project's meeting that is not saved yet, which [toUnsaved] opens.
 */
@Composable
internal fun MeetingRows(
    list: MeetingList?,
    busy: Boolean,
    connected: Boolean,
    problem: String?,
    retry: () -> Unit,
    scroll: LazyListState,
    main: Boolean,
    create: () -> Unit,
    open: (String) -> Unit,
    unsaved: String? = null,
    toUnsaved: () -> Unit = {},
) {
    StayAtTop(scroll, joined = problem != null)
    LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(bottom = Space.medium)) {
        if (problem != null) item(key = "problem") { Retry(problem, !connected || busy, retry) }
        if (list == null) {
            if (problem == null) item(key = "waiting") { ProjectWaiting("Loading meetings…") }
            return@LazyColumn
        }
        item(key = "new") {
            SButton(
                "New meeting", create, Modifier.fillMaxWidth().padding(bottom = Space.small),
                if (main) ButtonVariant.Primary else ButtonVariant.Secondary, enabled = !busy,
            )
        }
        if (unsaved != null) item(key = "own-draft") {
            ProjectRow(
                unsaved, "Not saved yet", SovraIcons.Compose,
                hint = "Go back to what you were writing", subtitleTone = TextTone.Warning, onClick = toUnsaved,
            )
        }
        if (list.meetings.isEmpty() && unsaved == null) item(key = "none") { ProjectHint("Take notes and turn follow-ups into tasks.") }
        items(list.meetings, key = { "meeting-${it.id}" }) {
            ProjectRow(
                it.title, "${whenSaved(it.updated)} · ${counted(it.actionCount, "card")}", SovraIcons.Calendar,
                enabled = connected && !busy, hint = "Open these meeting notes",
            ) { open(it.id) }
        }
    }
}

/**
 * One meeting. Leaving it with words that are not saved asks first.
 *
 * @param later leaves the meeting and keeps its words; null where they could not be found again.
 * @param onClosed after the notebook has put the meeting away.
 */
@Composable
internal fun MeetingEditor(
    book: MeetingNotebook,
    page: NotebookState,
    connected: Boolean,
    back: String,
    backIcon: ImageVector = SovraIcons.Back,
    later: (() -> Unit)? = null,
    onClosed: () -> Unit,
) {
    val draft = page.draft ?: return
    var discarding by remember(draft.id) { mutableStateOf(false) }
    val close = {
        book.back()
        onClosed()
    }
    val leave = { if (page.unsaved) discarding = true else close() }
    BackHandler { if (!page.busy) leave() }
    if (discarding) DiscardDialog(
        page, dismiss = { discarding = false }, keep = { discarding = false },
        discard = { discarding = false; close() },
        later = later?.let { keepAndLeave -> { discarding = false; keepAndLeave() } },
    )
    ProjectColumn(
        header = {
            ProjectHeader(if (page.saved == null) "New meeting" else "Meeting", back, leave, backIcon, backEnabled = !page.busy) {
                if (!page.unsaved && page.saved != null) {
                    IconAction(SovraIcons.Refresh, "Refresh meetings", book::refresh, enabled = connected && !page.busy)
                }
            }
        },
    ) { key(draft.id) { MeetingFields(book, page, draft, connected) } }
}

@Composable
private fun MeetingFields(book: MeetingNotebook, page: NotebookState, draft: MeetingDraft, connected: Boolean) {
    val palette = LocalPalette.current
    val preview = remember(draft.notes, page.saved) { page.preview }
    val enabled = !page.busy && page.newer == null
    val focus = remember { FocusRequester() }
    var editing by remember { mutableStateOf(TextFieldValue(draft.notes, TextRange(draft.notes.length))) }
    val notes = if (editing.text == draft.notes) editing else TextFieldValue(draft.notes)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Space.medium),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SText(page.shownProject, style = Type.label, tone = TextTone.Link)
        page.saved?.let { SText("Saved ${whenSaved(it.summary.updated)}", style = Type.caption, tone = TextTone.Secondary) }
        SText("Title", style = Type.label)
        BasicTextField(
            draft.title, { book.edit(title = it) },
            Modifier.meetingField("Meeting title"),
            singleLine = true, enabled = enabled, textStyle = Type.body.copy(color = palette.text), cursorBrush = SolidColor(palette.ring),
        )
        SText("Notes", style = Type.label)
        BasicTextField(
            notes, { editing = it; book.edit(notes = it.text) },
            Modifier.focusRequester(focus).meetingField("Meeting notes"),
            enabled = enabled, minLines = 4, maxLines = 10,
            textStyle = Type.body.copy(color = palette.text), cursorBrush = SolidColor(palette.ring),
        )
        SButton("Add action", {
            val next = draft.notes + (if (draft.notes.isEmpty() || draft.notes.endsWith('\n')) "" else "\n") + "Action: "
            editing = TextFieldValue(next, TextRange(next.length))
            book.edit(notes = next)
            focus.requestFocus()
        }, compact = true, variant = ButtonVariant.Ghost, enabled = enabled)
        if (preview.isEmpty()) {
            SText("Try “Todo: Call Malik tomorrow at 9am” on its own line. Times follow your computer.", style = Type.caption, tone = TextTone.Secondary)
        } else {
            Row(
                Modifier.fillMaxWidth().heightIn(min = Layout.control)
                    .toggleable(draft.addActions, enabled = enabled, role = Role.Switch) { book.edit(addActions = it) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SText("Add ${counted(preview.size, "card")} to the board", Modifier.weight(1f), style = Type.label)
                Switch(draft.addActions, null, enabled = enabled, colors = SwitchDefaults.colors(
                    checkedTrackColor = palette.primary, checkedThumbColor = palette.primaryForeground,
                    uncheckedTrackColor = palette.hover, uncheckedThumbColor = palette.mutedText,
                ))
            }
            var expand by remember { mutableStateOf(false) }
            val visible = if (expand) preview else preview.take(8)
            visible.forEach { SText("• $it", tone = if (draft.addActions) TextTone.Primary else TextTone.Secondary) }
            if (preview.size > 8) SButton(
                if (expand) "Show fewer" else "Show all ${preview.size} actions", { expand = !expand },
                variant = ButtonVariant.Ghost, compact = true,
            )
        }
        val newer = page.newer
        when {
            page.busy -> ProjectWaiting("Waiting for your computer…")
            !connected -> ProjectNote(Tone.Warning, "Reconnect to save. Your draft is still here.")
            newer != null -> ProjectNote(Tone.Warning, "This meeting changed on your computer")
            page.error != null -> ProjectNote(Tone.Danger, page.error)
            page.confirmation != null -> ProjectNote(if (page.unsaved) Tone.Info else Tone.Success, page.confirmation)
            draft.title.isNotBlank() || draft.notes.isNotBlank() -> draft.problem()?.let { SText(it, tone = TextTone.Secondary) }
        }
        when {
            newer != null -> {
                SText("On your computer", Modifier.semantics { heading() }, style = Type.label)
                SelectionContainer {
                    SText(
                        "${newer.summary.title}\n${newer.notes}",
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.control)).background(palette.surfaceContainerHigh).padding(12.dp),
                    )
                }
                SButton("Keep editing my draft", { book.resolve(true) }, Modifier.fillMaxWidth(), ButtonVariant.Primary, enabled = !page.busy)
                SButton("Replace my draft with this version", { book.resolve(false) }, Modifier.fillMaxWidth(), ButtonVariant.Danger, enabled = !page.busy)
            }
            page.checking -> SButton("Check save", book::check, Modifier.fillMaxWidth(), ButtonVariant.Primary, enabled = connected && !page.busy)
            else -> SButton(
                if (draft.addActions && preview.isNotEmpty()) "Save and add cards" else "Save notes",
                book::save, Modifier.fillMaxWidth(), ButtonVariant.Primary, enabled = connected && page.canSave, whyNot = draft.problem(),
            )
        }
        val cards = page.saved?.cards.orEmpty()
        if (cards.isNotEmpty()) {
            SText("On the board", Modifier.padding(top = Space.small).semantics { heading() }, style = Type.sectionTitle)
            cards.forEach { card ->
                SText("${card.title} · ${if (card.archived) "Archived" else card.status}")
                if (!card.archived && card.status != "Done") card.reminder?.let {
                    SText("Reminder ${it.replace('T', ' ')} · computer time", style = Type.caption, tone = TextTone.Secondary)
                }
            }
        }
    }
}

/** One tinted surface for typing. The outline is there only while it has the focus. */
@Composable
private fun Modifier.meetingField(label: String): Modifier {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.control)
    var focused by remember { mutableStateOf(false) }
    return this
        .fillMaxWidth()
        .heightIn(min = Layout.control)
        .onFocusChanged { focused = it.isFocused }
        .clip(shape)
        .background(p.surfaceContainerHigh)
        .border(2.dp, if (focused) p.ring else Color.Transparent, shape)
        .semantics { contentDescription = label }
        .padding(12.dp)
}
