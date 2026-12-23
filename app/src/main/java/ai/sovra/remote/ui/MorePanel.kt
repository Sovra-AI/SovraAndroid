/*
 * The More tab: every other part of Sovra (Team, Schedules, Models, Settings…), rebuilt
 * as phone screens. Text reads as text, buttons are rows, switches are switches and text
 * boxes get a typing bar. Every tap is a real, revision-guarded action on the computer.
 * Pages a `/` command opens (like /help) land here too.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.Chooser
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.Intent
import ai.sovra.remote.protocol.PageItem
import ai.sovra.remote.protocol.SovraPage
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.closeChooser
import ai.sovra.remote.protocol.describe
import ai.sovra.remote.protocol.findComposer
import ai.sovra.remote.protocol.openChatPage
import ai.sovra.remote.protocol.openPage
import ai.sovra.remote.protocol.pressOnPage
import ai.sovra.remote.protocol.showsCode
import ai.sovra.remote.protocol.pages
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.tidyLabel
import ai.sovra.remote.protocol.typeChoice
import ai.sovra.remote.protocol.typeInto
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/** How long after a press on a page the phone follows the computer to Chat or Code. */
private const val FOLLOW_MILLIS = 10_000L

/** From this many choices on, the chooser offers a box to narrow them. */
private const val LONG_LIST = 8

/** An icon for the pages people know by name; everything else gets the grid. */
private fun pageIcon(label: String) = when (label.trim().lowercase()) {
    "skills" -> SovraIcons.Skills
    "settings" -> SovraIcons.Settings
    "chat" -> SovraIcons.Chat
    "team", "groups" -> SovraIcons.Team
    "projects" -> SovraIcons.Folder
    "schedules" -> SovraIcons.Calendar
    "models" -> SovraIcons.Chip
    "artifacts" -> SovraIcons.Document
    "training" -> SovraIcons.Book
    "my ai's", "my ais" -> SovraIcons.Person
    "knowledge" -> SovraIcons.Stack
    "connections" -> SovraIcons.Link
    else -> SovraIcons.More
}

@Composable
fun MorePanel(
    store: RemoteStore,
    snapshot: InspectResult,
    disabled: Boolean,
    onChat: () -> Unit,
    onScroll: (UiElement, Int) -> Unit,
    title: String? = null,
    onOpened: (String) -> Unit = {},
    /** Code has a screen of its own on the phone. */
    onCode: () -> Unit = {},
) {
    val notebook by store.meetings.state.collectAsState()
    if (notebook.open) {
        Meetings(store.meetings, notebook, connected = !disabled)
        return
    }
    // Chat and Code have screens of their own: with either open on the computer, More lists
    // what else there is instead of rebuilding that page.
    val chat = remember(snapshot) { findComposer(snapshot) != null }
    val code = remember(snapshot) { showsCode(snapshot) }
    // When a control on the open page was last pressed. A press that takes the computer to
    // Chat or Code (My AIs' own Chat button) takes the phone there too, as it does on the
    // computer; the phone's own Back does not.
    var pressedAt by remember { mutableStateOf<Long?>(null) }
    fun follow(screen: () -> Unit) {
        val at = pressedAt ?: return
        if (System.currentTimeMillis() - at >= FOLLOW_MILLIS) return
        pressedAt = null
        screen()
    }
    LaunchedEffect(chat) { if (chat) follow(onChat) }
    LaunchedEffect(code) { if (code) follow(onCode) }
    val press: (UiElement) -> Unit = {
        pressedAt = System.currentTimeMillis()
        store.launch { store.perform { client -> pressOnPage(client, it.ref()) } }
    }
    PullToUpdate(onUpdate = { store.pullScreen() }, modifier = Modifier.fillMaxSize()) {
        if (chat || code) {
            Directory(snapshot, disabled, store.meetings::open, onOpen = { page ->
                val label = page.label?.trim().orEmpty()
                if (label.lowercase() == "chat") onChat() else if (label.lowercase() == "code") onCode() else {
                    onOpened(label)
                    store.launch { store.act(Intent.Click(page.ref())) }
                }
            })
        } else {
            val read = remember(snapshot) { openPage(snapshot) }
            PageView(store, read, disabled, press, title, onBack = {
                pressedAt = null
                store.launch { store.perform { openChatPage(it) } }
            }, onScroll)
        }
    }
}

/** Every part of Sovra, as a list. */
@Composable
private fun Directory(snapshot: InspectResult, disabled: Boolean, meetings: () -> Unit, onOpen: (UiElement) -> Unit) {
    val shortcuts = remember(snapshot) { pages(snapshot).filter { it.label?.trim()?.lowercase() != "chat" } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.small), modifier = Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(horizontal = Space.compact, vertical = Space.small), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                SText("Everything in Sovra", Modifier.semantics { heading() }, style = Type.pageTitle)
                SText("Open any part of Sovra. It shows up here, made for your phone.", tone = TextTone.Secondary)
            }
        }
        item {
            ListRow("Meetings", "Project notes and board actions", enabled = !disabled, icon = SovraIcons.Calendar, onClick = meetings)
        }
        if (shortcuts.isEmpty()) {
            item {
                Card(subtle = true) {
                    SText("Open Sovra’s main window on your computer to see more pages here.", tone = TextTone.Secondary)
                }
            }
        }
        items(shortcuts, key = { it.target }) { page ->
            val label = page.label?.trim().orEmpty()
            ListRow(label, enabled = !disabled, hint = "Open $label", icon = pageIcon(label)) { onOpen(page) }
        }
    }
}

/**
 * A page of Sovra, or one part of a page, rebuilt from what Sovra shows: no pictures of
 * the computer. `read` is what the computer shows now.
 */
@Composable
internal fun PageView(
    store: RemoteStore,
    read: SovraPage,
    disabled: Boolean,
    press: (UiElement) -> Unit,
    opened: String?,
    onBack: () -> Unit,
    onScroll: (UiElement, Int) -> Unit,
    backLabel: String = "Back to everything in Sovra",
) {
    val p = LocalPalette.current
    // A page that does not name itself often starts by repeating the name it was opened by.
    val page = remember(read, opened) {
        val first = read.items.firstOrNull()
        val repeats = (first as? PageItem.Text)?.text ?: (first as? PageItem.Heading)?.text
        if (read.title == null && repeats != null && repeats == opened) {
            read.copy(items = read.items.drop(1).dropWhile { it is PageItem.Break })
        } else {
            read
        }
    }
    var field by remember { mutableStateOf<UiElement?>(null) }
    var text by remember { mutableStateOf("") }
    val typing = remember { FocusRequester() }
    // The typing bar takes the keyboard as soon as a box is chosen.
    LaunchedEffect(field) { if (field != null) runCatching { typing.requestFocus() } }
    // Another page (or the same page without that box) leaves nothing to type into.
    LaunchedEffect(read) {
        val target = field
        if (target != null && read.items.none { it.key == target.target }) field = null
    }

    val closeChoices: () -> Unit = { store.launch { store.perform { closeChooser(it) } } }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
            // Back first closes an open list of choices, as Escape does on the computer.
            IconAction(SovraIcons.Back, backLabel, { if (page.chooser != null) closeChoices() else onBack() }, enabled = !disabled)
            SText(page.title ?: opened ?: "Sovra", Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle, maxLines = 1)
        }
        val chooser = page.chooser
        if (chooser != null) {
            ChooserView(store, chooser, disabled, press, onCancel = closeChoices, modifier = Modifier.weight(1f))
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if ((page.title ?: opened) == "Projects") item {
                ListRow("Project meetings", "Take notes on this phone", enabled = !disabled, icon = SovraIcons.Calendar, onClick = store.meetings::open)
            }
            if (page.items.isEmpty()) {
                item { SText("Nothing to show on this page yet.", Modifier.padding(Space.small), tone = TextTone.Secondary) }
            }
            items(page.items, key = { it.key }) { item ->
                when (item) {
                    is PageItem.Heading -> SText(
                        item.text, Modifier.padding(top = Space.small, start = Space.compact).semantics { heading() }, style = Type.sectionTitle,
                    )
                    is PageItem.Text -> SText(item.text, Modifier.padding(horizontal = Space.compact), tone = TextTone.Secondary)
                    is PageItem.Action -> ControlRow(item.element.describe(), item.element, disabled, onClick = { press(item.element) }) {
                        SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
                    }
                    is PageItem.Toggle -> ControlRow(item.element.describe(), item.element, disabled, onClick = { press(item.element) }) {
                        Switch(
                            item.on, { press(item.element) },
                            enabled = !disabled && item.element.disabled != true,
                            colors = SwitchDefaults.colors(checkedTrackColor = p.primary, uncheckedTrackColor = p.hover),
                        )
                    }
                    // The row says it is the chosen one; a described tick would replace its name.
                    is PageItem.Choice -> ControlRow(
                        item.element.describe(), item.element, disabled, selected = item.chosen,
                        modifier = Modifier.semantics { selected = item.chosen },
                        onClick = { press(item.element) },
                    ) {
                        if (item.chosen) SIcon(SovraIcons.Check, null, tint = p.link, size = 20.dp)
                    }
                    is PageItem.Field -> ControlRow(
                        item.element.describe(), item.element, disabled, subtitle = "Tap to type",
                        onClick = {
                            press(item.element)
                            text = ""
                            field = item.element
                        },
                    ) { SIcon(SovraIcons.Keyboard, null, tint = p.link, size = 20.dp) }
                    is PageItem.Picker -> ControlRow(
                        item.name, item.element, disabled, subtitle = item.value ?: "Tap to choose",
                        modifier = Modifier.semantics { stateDescription = item.value.orEmpty() },
                        onClick = { press(item.element) },
                    ) { SIcon(SovraIcons.Chevron, null, Modifier.rotate(90f), tint = p.link, size = 18.dp) }
                    is PageItem.Break -> Box(Modifier.fillMaxWidth().padding(vertical = Space.small).height(1.dp).background(p.border))
                }
            }
            page.scroll?.let { region ->
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        SButton("Back up", { onScroll(region, 5) }, Modifier.weight(1f), compact = true, variant = ButtonVariant.Ghost, enabled = !disabled)
                        SButton("Show more", { onScroll(region, -5) }, Modifier.weight(1f), compact = true, enabled = !disabled)
                    }
                }
            }
        }

        field?.takeIf { page.chooser == null }?.let { target ->
            val shape = RoundedCornerShape(Radius.panel)
            Column(
                Modifier.fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.border, shape).padding(Space.small),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SText("Typing into “${target.describe()}”", Modifier.weight(1f).padding(start = Space.compact), style = Type.caption, tone = TextTone.Secondary, maxLines = 1)
                    IconAction(SovraIcons.Close, "Stop typing", { field = null }, size = Layout.compactControl)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically) {
                    val box = RoundedCornerShape(Radius.button)
                    Box(
                        Modifier.weight(1f).heightIn(min = Layout.control).clip(box).background(p.canvas).border(1.dp, p.controlBorder, box).padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (text.isEmpty()) SText("Write here", tone = TextTone.Muted, maxLines = 1)
                        BasicTextField(
                            text, { text = it },
                            Modifier.fillMaxWidth().focusRequester(typing).semantics { contentDescription = "Text for ${target.describe()} on your computer" },
                            singleLine = true, textStyle = Type.body.copy(color = p.text), cursorBrush = SolidColor(p.ring),
                        )
                    }
                    SButton("Type", {
                        val words = text
                        store.launch { if (store.perform { typeInto(it, target, words) }) text = "" }
                    }, variant = ButtonVariant.Primary, enabled = !disabled && text.isNotEmpty())
                }
                SButton("Press Enter", { store.launch { store.act(Intent.Key("enter")) } }, Modifier.fillMaxWidth(), compact = true, variant = ButtonVariant.Ghost, enabled = !disabled)
            }
        }
    }
}

/** One control on a page as a full-width, thumb-sized row. */
@Composable
private fun ControlRow(
    title: String,
    element: UiElement,
    disabled: Boolean,
    subtitle: String? = null,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    val off = element.disabled == true
    val title = tidyLabel(title)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control + 8.dp)
            .clip(shape)
            .background(if (selected) p.selection else p.surface)
            .border(1.dp, if (selected) p.ring else p.border, shape)
            .alpha(if (off) 0.5f else 1f)
            .clickable(enabled = !disabled && !off, role = Role.Button, onClickLabel = title, onClick = onClick)
            .padding(horizontal = Space.medium, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            SText(title, style = Type.label, maxLines = 3)
            val note = if (off) "Not available right now" else subtitle
            note?.let { SText(it, style = Type.caption, tone = TextTone.Muted) }
        }
        trailing()
    }
}

/**
 * The choices of a picker that is open on the computer. Tapping one chooses it there. A
 * picker that does not name its choices asks for the words instead, as typed into its
 * search box on the computer.
 */
@Composable
private fun ChooserView(
    store: RemoteStore,
    chooser: Chooser,
    disabled: Boolean,
    press: (UiElement) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    var words by remember { mutableStateOf("") }
    // A long list (many AIs) gets a box that narrows it on the computer.
    val searchable = chooser.search != null && (chooser.options.isEmpty() || chooser.options.size >= LONG_LIST)
    val submit = submit@{
        val text = words
        if (text.isBlank()) return@submit
        words = ""
        val search = chooser.search
        if (chooser.options.isEmpty()) store.launch { store.perform { typeChoice(it, text) } }
        else if (search != null) store.launch { store.perform { typeInto(it, search, text) } }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SText(chooser.name, Modifier.semantics { heading() }, style = Type.label)
        chooser.value?.let { SText("Now: $it", style = Type.caption, tone = TextTone.Secondary) }
        if (searchable) {
            SText(
                if (chooser.options.isEmpty()) "Type the choice you want, or the start of it. The list of choices is open on your computer."
                else "Too many to show at once? Type part of a name to narrow the list.",
                style = Type.caption, tone = TextTone.Secondary,
            )
            SearchBox(
                words, { words = it },
                if (chooser.options.isEmpty()) "For example: ${chooser.value ?: "the name"}" else "Find a choice",
                onSearch = submit,
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            items(chooser.options, key = { it.element.target }) { option ->
                ControlRow(
                    option.label, option.element, disabled, selected = option.chosen,
                    modifier = Modifier.semantics { selected = option.chosen },
                    onClick = { press(option.element) },
                ) { if (option.chosen) SIcon(SovraIcons.Check, null, tint = p.link, size = 20.dp) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SButton("Cancel", onCancel, Modifier.weight(1f), variant = ButtonVariant.Ghost, enabled = !disabled)
            if (chooser.options.isEmpty()) {
                SButton("Choose", submit, Modifier.weight(1f), variant = ButtonVariant.Primary, enabled = !disabled && words.isNotBlank())
            }
        }
    }
}
