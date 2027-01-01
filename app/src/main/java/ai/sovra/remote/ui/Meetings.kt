package ai.sovra.remote.ui

import ai.sovra.remote.data.MeetingNotebook
import ai.sovra.remote.data.NotebookState
import ai.sovra.remote.protocol.MeetingDraft
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

private fun whenSaved(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))
private fun number(count: Int, what: String) = if (count == 1) "1 $what" else "$count ${what}s"

@Composable
internal fun Meetings(book: MeetingNotebook, page: NotebookState, connected: Boolean, embedded: Boolean = false) {
    val p = LocalPalette.current
    val list = page.list
    val draft = page.draft
    var discarding by remember { mutableStateOf(false) }
    val back = {
        if (page.dirty || page.checking) discarding = true else book.back()
    }
    BackHandler(enabled = !embedded || draft != null) { if (!page.busy) back() }
    if (discarding) AlertDialog(
        onDismissRequest = { discarding = false },
        containerColor = p.surface,
        title = { SText("Discard this draft?", style = Type.sectionTitle) },
        text = { SText("Only the saved meeting and its board cards will remain.") },
        confirmButton = { SButton("Discard draft", { discarding = false; book.back() }, variant = ButtonVariant.Danger) },
        dismissButton = { SButton("Keep editing", { discarding = false }) },
    )
    Column(Modifier.fillMaxSize().dismissKeyboardOnTap(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!embedded || draft != null) {
                IconAction(SovraIcons.Back, when {
                    draft != null -> "Back to meetings"
                    list != null -> "Back to projects"
                    else -> "Back to More"
                }, back, enabled = !page.busy)
            }
            SText(
                if (draft == null) "Meetings" else if (page.saved == null) "New meeting" else "Meeting",
                Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle,
            )
            if (draft == null || !page.dirty && page.saved != null) {
                IconAction(SovraIcons.Refresh, "Refresh meetings", book::refresh, enabled = connected && !page.busy)
            }
        }
        if (draft != null) {
            key(draft.id) { Editor(book, page, draft, connected) }
        } else key(list?.project) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                item {
                    if (!embedded) {
                        SText(list?.name ?: page.projectName ?: "Choose a project", style = Type.sectionTitle)
                    }
                    if (page.busy) SText("Loading…", tone = TextTone.Secondary)
                    else if (page.error != null) {
                        SText(page.error, tone = TextTone.Warning)
                        SButton("Try again", book::refresh, enabled = connected)
                    }
                }
                if (list == null) {
                    if (!embedded) {
                        if (page.projects.isEmpty() && !page.busy && page.error == null) item {
                            SText("Create a project in Sovra on your computer, then refresh here.", tone = TextTone.Secondary)
                        }
                        items(page.projects, key = { it.id }) {
                            ListRow(it.name, number(it.count, "meeting"), enabled = connected && !page.busy, icon = SovraIcons.Folder) {
                                book.choose(it.id)
                            }
                        }
                    }
                } else {
                    item {
                        SButton("New meeting", book::create, Modifier.fillMaxWidth(), ButtonVariant.Primary, enabled = !page.busy)
                        if (list.meetings.isEmpty() && !page.busy) SText(
                            "Take notes here and turn follow-ups into cards on this project’s board.",
                            Modifier.padding(vertical = Space.medium), tone = TextTone.Secondary,
                        )
                    }
                    items(list.meetings, key = { it.id }) {
                        ListRow(it.title, "${whenSaved(it.updated)} · ${number(it.actionCount, "card")}", enabled = connected && !page.busy) {
                            book.read(it.id)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Editor(book: MeetingNotebook, page: NotebookState, draft: MeetingDraft, connected: Boolean) {
    val palette = LocalPalette.current
    val preview = remember(draft.notes, page.saved) { page.preview }
    val enabled = !page.busy && page.newer == null
    val focus = remember { FocusRequester() }
    var editing by remember { mutableStateOf(TextFieldValue(draft.notes, TextRange(draft.notes.length))) }
    val notes = if (editing.text == draft.notes) editing else TextFieldValue(draft.notes)
    val shape = RoundedCornerShape(Radius.button)
    val field = Modifier.fillMaxWidth().heightIn(min = Layout.control)
        .background(palette.surface, shape).border(1.dp, palette.controlBorder, shape)
    val dismissOnScroll = rememberDismissKeyboardOnScroll()
    Column(
        Modifier.fillMaxSize().nestedScroll(dismissOnScroll).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SText(checkNotNull(page.list).name, style = Type.label, tone = TextTone.Link)
        page.saved?.let { SText("Saved ${whenSaved(it.summary.updated)}", style = Type.caption, tone = TextTone.Secondary) }
        SText("Title", style = Type.label)
        BasicTextField(
            draft.title, { book.edit(title = it) },
            field.semantics { contentDescription = "Meeting title" }.padding(12.dp),
            singleLine = true, enabled = enabled, textStyle = Type.body.copy(color = palette.text), cursorBrush = SolidColor(palette.ring),
        )
        SText("Notes", style = Type.label)
        BasicTextField(
            notes, { editing = it; book.edit(notes = it.text) },
            field.focusRequester(focus).semantics { contentDescription = "Meeting notes" }.padding(12.dp),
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
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Layout.control)
                        .toggleable(draft.addActions, enabled = enabled, role = Role.Switch) { book.edit(addActions = it) },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    SText("Add ${number(preview.size, "card")} to the board", Modifier.weight(1f), style = Type.label)
                    Switch(draft.addActions, null, enabled = enabled, colors = SwitchDefaults.colors(
                        checkedTrackColor = palette.primary, checkedThumbColor = palette.primaryForeground,
                        uncheckedTrackColor = palette.hover, uncheckedThumbColor = palette.mutedText,
                    ))
                }
                if (draft.addActions && page.boards.size > 1) {
                    val selectedBoard = draft.boardId ?: page.boards.first().id
                    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                        SText("Add cards to:", style = Type.caption, tone = TextTone.Secondary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Space.small),
                            verticalArrangement = Arrangement.spacedBy(Space.small),
                        ) {
                            page.boards.forEach { board ->
                                val chosen = board.id == selectedBoard
                                val chipShape = RoundedCornerShape(Radius.pill)
                                Row(
                                    Modifier
                                        .heightIn(min = Layout.control)
                                        .clip(chipShape)
                                        .background(if (chosen) palette.selection else palette.surfaceContainerHigh)
                                        .border(0.5.dp, if (chosen) palette.ring.copy(alpha = 0.5f) else palette.hairline, chipShape)
                                        .clickable(enabled = enabled, role = Role.RadioButton) {
                                            book.chooseBoard(board.id)
                                        }
                                        .semantics {
                                            semanticsSelected = chosen
                                            contentDescription = "Add cards to ${board.name}"
                                        }
                                        .padding(horizontal = 14.dp, vertical = Space.small),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Space.snug),
                                ) {
                                    Box(
                                        Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(palette.boardTone(board.colorIndex)),
                                    )
                                    SText(
                                        board.name,
                                        style = Type.label,
                                        tone = if (chosen) TextTone.Link else TextTone.Secondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                var expand by remember { mutableStateOf(false) }
                val visible = if (expand) preview else preview.take(8)
                visible.forEach { SText("• $it", tone = if (draft.addActions) TextTone.Primary else TextTone.Secondary) }
                if (preview.size > 8) SButton(
                    if (expand) "Show fewer" else "Show all ${preview.size} actions", { expand = !expand },
                    variant = ButtonVariant.Ghost,
                )
            }
        }
        val status = when {
            page.busy -> "Waiting for your computer…"
            !connected -> "Reconnect to save. Your draft is still here."
            page.error != null -> page.error
            page.confirmation != null -> page.confirmation
            draft.title.isNotBlank() || draft.notes.isNotBlank() -> draft.problem()
            else -> null
        }
        if (status != null) SText(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            tone = if (page.confirmation != null && connected) TextTone.Success else TextTone.Secondary)
        when {
            page.newer != null -> Card(Modifier.fillMaxWidth()) {
                SText("This meeting changed on your computer", style = Type.label)
                SelectionContainer {
                    SText("${page.newer.summary.title}\n${page.newer.notes}")
                }
                SButton("Keep editing my draft", { book.resolve(true) }, Modifier.fillMaxWidth())
                SButton("Replace my draft with this version", { book.resolve(false) }, Modifier.fillMaxWidth(), ButtonVariant.Danger)
            }
            page.checking -> SButton("Check save", book::check, Modifier.fillMaxWidth(), enabled = connected && !page.busy)
            else -> SButton(
                if (draft.addActions && preview.isNotEmpty()) "Save and add cards" else "Save notes",
                book::save, Modifier.fillMaxWidth(), ButtonVariant.Primary, enabled = connected && page.canSave, whyNot = draft.problem(),
            )
        }
        val cards = page.saved?.cards.orEmpty()
        if (cards.isNotEmpty()) {
            SText("On the board", Modifier.padding(top = Space.small).semantics { heading() }, style = Type.sectionTitle)
            cards.forEach { card ->
                val boardLabel = card.boardName?.let { " · $it" }.orEmpty()
                SText("${card.title}$boardLabel · ${if (card.archived) "Archived" else card.status}")
                if (!card.archived && card.status != "Done") card.reminder?.let {
                    SText("Reminder ${it.replace('T', ' ')} · computer time", style = Type.caption, tone = TextTone.Secondary)
                }
            }
        }
    }
}
