/*
 * The More tab: every other part of Sovra (Meetings, Projects, Code, Skills, Plugins,
 * Team, Artifacts, Schedules, Groups, Models, Training, Knowledge, Connections,
 * Settings…), rebuilt as phone screens. Text reads as text, alerts are warning banners,
 * buttons are rows, switches are switches, sliders step with −/+ keys, and text boxes get
 * an upgraded typing bar. Every tap is a real, revision-guarded action on the computer.
 * Pages a `/` command opens (like /help) land here too.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.MediaCache
import ai.sovra.remote.data.PhoneAudioPlayer
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.ChatMediaItem
import ai.sovra.remote.protocol.ChatMediaKind
import ai.sovra.remote.protocol.Chooser
import ai.sovra.remote.protocol.DirectoryEntry
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.Intent
import ai.sovra.remote.protocol.MediaLibraryRow
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.PageItem
import ai.sovra.remote.protocol.SovraPage
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.closeChooser
import ai.sovra.remote.protocol.describe
import ai.sovra.remote.protocol.directoryEntries
import ai.sovra.remote.protocol.fillField
import ai.sovra.remote.protocol.findComposer
import ai.sovra.remote.protocol.openPage
import ai.sovra.remote.protocol.openSidebarPage
import ai.sovra.remote.protocol.pageBackButton
import ai.sovra.remote.protocol.pressOnPage
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.showsCode
import ai.sovra.remote.protocol.tidyLabel
import ai.sovra.remote.protocol.typeChoice
import ai.sovra.remote.protocol.typeInto
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How long after a press on a page the phone follows the computer to Chat or Code. */
private const val FOLLOW_MILLIS = 10_000L

/** From this many choices on, the chooser offers a box to narrow them. */
private const val LONG_LIST = 8

/** An icon for the pages people know by name; everything else gets the grid. */
private fun pageIcon(idOrLabel: String) = when (idOrLabel.trim().lowercase()) {
    "meetings" -> SovraIcons.Calendar
    "skills" -> SovraIcons.Skills
    "settings" -> SovraIcons.Settings
    "chat" -> SovraIcons.Chat
    "code" -> SovraIcons.Code
    "team" -> SovraIcons.Team
    "groups" -> SovraIcons.Heart
    "projects" -> SovraIcons.Folder
    "plugins" -> SovraIcons.Plugins
    "schedules" -> SovraIcons.Calendar
    "workflows" -> SovraIcons.Workflow
    "models" -> SovraIcons.Chip
    "artifacts", "records" -> SovraIcons.Document
    "training" -> SovraIcons.Book
    // Only an older computer lists this page; its content is now the top of Models.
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
    onLibrary: ((String) -> Unit)? = null,
    /** Code has a screen of its own on the phone. */
    onCode: () -> Unit = {},
    onOpenWorkspace: (String) -> Unit = {},
    /** Workflows have pages of their own on the phone. */
    onOpenWorkflows: () -> Unit = {},
    browsingDirectory: Boolean = true,
    onBrowsingDirectoryChange: (Boolean) -> Unit = {},
    activeFieldTarget: String? = null,
    onActiveFieldChange: (String?) -> Unit = {},
    twoPane: Boolean = false,
    directoryWidth: Dp = 260.dp,
    tightKeyboard: Boolean = false,
    /** Native Sovra Groups screen. */
    onOpenGroups: () -> Unit = {},
) {
    val p = LocalPalette.current
    val notebook by store.meetings.state.collectAsState()
    val groupsState by store.groups.state.collectAsState()
    LaunchedEffect(disabled) {
        if (!disabled) store.groups.refreshUnreadSilently()
    }
    val read = remember(snapshot) { openPage(snapshot) }
    val backButton = remember(read) { pageBackButton(read) }
    // Chat and Code have screens of their own: guard against activeTab != "Chat" so a
    // non-Chat page never pulls the phone back to Chat.
    val chat = remember(snapshot) {
        (snapshot.activeTab == null || snapshot.activeTab == "Chat") && findComposer(snapshot) != null
    }
    val code = remember(snapshot) { showsCode(snapshot) }
    // When a control on the open page was last pressed. A press that takes the computer to
    // Chat or Code (Models' own Go to chat button) takes the phone there too, as it does on the
    // computer; the phone's own Back does not.
    var pressedAt by remember { mutableStateOf<Long?>(null) }
    fun follow(screen: () -> Unit) {
        val at = pressedAt ?: return
        if (System.currentTimeMillis() - at >= FOLLOW_MILLIS) return
        pressedAt = null
        screen()
    }
    LaunchedEffect(chat, snapshot.activeTab) {
        if (chat && (snapshot.activeTab == null || snapshot.activeTab == "Chat")) follow(onChat)
    }
    LaunchedEffect(code) { if (code) follow(onCode) }

    val press: (UiElement) -> Unit = {
        pressedAt = System.currentTimeMillis()
        store.launch { store.perform { client -> pressOnPage(client, it.ref()) } }
    }
    val stepSlider: (UiElement, String) -> Unit = { element, key ->
        pressedAt = System.currentTimeMillis()
        store.launch {
            store.perform { client ->
                when (val focused = pressOnPage(client, element.ref())) {
                    is Outcome.Ok -> client.act(Intent.Key(key))
                    is Outcome.Failed -> focused
                }
            }
        }
    }
    // Leaving the meeting that is open here asks first when it is not saved. One that was put
    // away is not in the way: it stays as it is, and nothing is asked.
    val ask = rememberDraftGate(store.meetings, onDraft = {}, later = true)
    val leaveMeetings: (() -> Unit) -> Unit = { next ->
        if (store.meetings.state.value.open) ask {
            store.meetings.putAway()
            next()
        } else next()
    }
    val openEntry: (DirectoryEntry) -> Unit = { entry ->
        leaveMeetings {
            onActiveFieldChange(null)
            val idLower = entry.id.trim().lowercase()
            when {
                onLibrary != null && idLower in setOf("projects", "artifacts", "knowledge") -> onLibrary(idLower)
                idLower == "chat" -> onChat()
                idLower == "code" -> onCode()
                idLower == "workflows" -> onOpenWorkflows()
                idLower == "groups" -> onOpenGroups()
                else -> store.launch {
                    if (store.perform { client -> openSidebarPage(client, id = entry.id, label = entry.label) }) {
                        onOpened(entry.label)
                        onBrowsingDirectoryChange(false)
                    }
                }
            }
        }
    }
    val openMeetings: () -> Unit = {
        onActiveFieldChange(null)
        store.meetings.open()
    }
    // From a page of the computer: the notebook is not open then.
    val backToDirectory: () -> Unit = {
        pressedAt = null
        onActiveFieldChange(null)
        onBrowsingDirectoryChange(true)
    }

    // Back priority: close active field -> close chooser -> desktop sub-page back -> Directory.
    val handleBack = !notebook.open && (
        activeFieldTarget != null ||
            (!chat && !code && (read.chooser != null || backButton != null || (!twoPane && !browsingDirectory)))
        )
    BackHandler(enabled = handleBack) {
        when {
            activeFieldTarget != null -> onActiveFieldChange(null)
            !chat && !code && read.chooser != null && !disabled ->
                store.launch { store.perform { closeChooser(it) } }
            !chat && !code && backButton != null && !disabled ->
                press(backButton)
            else -> backToDirectory()
        }
    }

    val isProjects = remember(snapshot, read, title) {
        snapshot.activeTab.equals("Projects", ignoreCase = true) ||
            (read.title ?: title)?.trim().equals("Projects", ignoreCase = true)
    }
    val activeTabLower = (snapshot.activeTab ?: read.title ?: title)?.trim()?.lowercase()
    val workspacePlugin = snapshot.activeWorkspacePlugin?.takeIf {
        activeTabLower == "plugins" || activeTabLower == "skills"
    }

    val detailPane: @Composable () -> Unit = {
        if (notebook.open) {
            Meetings(store.meetings, notebook, connected = !disabled)
        } else if (chat || code) {
            Box(Modifier.fillMaxSize().padding(Space.medium), contentAlignment = Alignment.Center) {
                Card(subtle = true) {
                    SText("Choose an option", Modifier.semantics { heading() }, style = Type.sectionTitle)
                    SText(
                        "Pick any part of Sovra from the list to view and control it here.",
                        tone = TextTone.Secondary,
                    )
                }
            }
        } else if (snapshot.activeTab.equals("Workflows", ignoreCase = true)) {
            // The computer shows its own page. The phone's say the same, and can do more.
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                PageHeading(back = { if (!twoPane) IconAction(SovraIcons.Back, "Back to everything in Sovra", backToDirectory, enabled = !disabled) }) {
                    SText("Workflows", Modifier.semantics { heading() }, style = Type.sectionTitle)
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Space.medium), contentAlignment = Alignment.Center) {
                    Card(Modifier.verticalScroll(rememberScrollState()), subtle = true) {
                        SText("Workflows have pages of their own on this phone.", tone = TextTone.Secondary)
                        SButton("Open Workflows", onOpenWorkflows, Modifier.fillMaxWidth().heightIn(min = Layout.touch), variant = ButtonVariant.Primary)
                    }
                }
            }
        } else key(snapshot.activeTab ?: title ?: read.title) {
            // In split view the detail stays mounted. Keep its scroll position across
            // refreshes of this page, but never carry it into another destination.
            PageView(
                store = store,
                read = read,
                disabled = disabled,
                press = press,
                opened = title,
                onBack = {
                    if (backButton != null) press(backButton) else backToDirectory()
                },
                onScroll = onScroll,
                backLabel = when {
                    read.chooser != null -> "Close choices"
                    backButton != null -> backButton.describe()
                    twoPane -> null
                    else -> "Back to everything in Sovra"
                },
                onShowOptions = if (twoPane) null else backToDirectory,
                onStepSlider = stepSlider,
                isProjects = isProjects,
                onOpenMeetings = openMeetings,
                workspacePlugin = workspacePlugin,
                onOpenWorkspace = onOpenWorkspace,
                activeFieldTarget = activeFieldTarget,
                onActiveFieldChange = onActiveFieldChange,
                tightKeyboard = tightKeyboard,
            )
        }
    }

    if (twoPane) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Keep leading pane <= 42% on medium/foldable widths with a generous center gutter
            // so splits stay clear of a center fold and neither pane collapses.
            val gutter = if (maxWidth <= 840.dp) 18.dp else Space.medium
            val listWidth = (maxWidth * 0.42f).coerceAtMost(directoryWidth)
            Row(Modifier.fillMaxSize()) {
                PullToUpdate(onUpdate = { store.pullScreen() }, modifier = Modifier.width(listWidth).fillMaxHeight()) {
                    MoreDirectory(
                        snapshot = snapshot,
                        disabled = disabled,
                        meetingsSelected = notebook.open,
                        meetingsUnsaved = notebook.unsaved,
                        meetings = openMeetings,
                        onOpen = openEntry,
                        tightKeyboard = tightKeyboard,
                        // Beside its picture the longest word is whole only where the list is this wide.
                        compact = listWidth < 110.dp + 100.dp * LocalDensity.current.fontScale,
                        groupsUnread = groupsState.totalUnread,
                    )
                }
                Box(Modifier.width(gutter))
                PullToUpdate(onUpdate = { store.pullScreen() }, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    // The bird stands on the list beside this.
                    CompositionLocalProvider(LocalBird provides null, content = detailPane)
                }
            }
        }
    } else {
        if (notebook.open) {
            Meetings(store.meetings, notebook, connected = !disabled)
            return
        }
        PullToUpdate(onUpdate = { store.pullScreen() }, modifier = Modifier.fillMaxSize()) {
            if (browsingDirectory || chat || code) {
                MoreDirectory(
                    snapshot = snapshot,
                    disabled = disabled,
                    meetingsSelected = false,
                    meetingsUnsaved = notebook.unsaved,
                    meetings = openMeetings,
                    onOpen = openEntry,
                    tightKeyboard = tightKeyboard,
                    groupsUnread = groupsState.totalUnread,
                )
            } else {
                detailPane()
            }
        }
    }
}

/**
 * Every part of Sovra, as a list with friendly subtitles and live badges.
 *
 * @param meetingsUnsaved the notebook holds a meeting that is not saved, which [meetings] opens.
 */
@Composable
internal fun MoreDirectory(
    snapshot: InspectResult,
    disabled: Boolean,
    meetingsSelected: Boolean,
    meetings: () -> Unit,
    onOpen: (DirectoryEntry) -> Unit,
    tightKeyboard: Boolean = false,
    compact: Boolean = false,
    groupsUnread: Int = 0,
    meetingsUnsaved: Boolean = false,
) {
    val entries = remember(snapshot, groupsUnread) {
        val notebook = DirectoryEntry("meetings", "Meetings", "Take project notes and turn actions into tasks on a board.")
        val desktop = directoryEntries(snapshot)
        fun same(page: DirectoryEntry, id: String) =
            page.id.trim().equals(id, ignoreCase = true) || page.label.trim().equals(id, ignoreCase = true)
        val existingGroups = desktop.firstOrNull { same(it, "groups") }
        val groups = DirectoryEntry(
            id = "groups",
            label = "Groups",
            subtitle = "Start or join a Sovra group, invite people and share notes.",
            badge = groupsUnread.takeIf { it > 0 }?.toString() ?: existingGroups?.badge,
            active = existingGroups?.active == true,
            element = existingGroups?.element,
        )
        val native = listOf(
            groups,
            notebook,
            DirectoryEntry("projects", "Projects", "Start a project chat or find a conversation."),
            DirectoryEntry("artifacts", "Artifacts", "Find saved work, notes, files, meetings and recordings."),
        )
        val nativeIds = listOf("groups", "meetings", "projects", "artifacts")
        native.map { row ->
            if (row.id == "groups" || row.id == "meetings") {
                row
            } else {
                desktop.firstOrNull { it.id.equals(row.id, ignoreCase = true) }?.copy(subtitle = row.subtitle) ?: row
            }
        } + desktop.filterNot { page -> nativeIds.any { same(page, it) } }
    }
    val showDescriptions = !tightKeyboard && !compact
    val title: @Composable (Modifier) -> Unit = { where ->
        PageHeading(where.padding(horizontal = Space.compact)) {
            SText("Everything in Sovra", Modifier.semantics { heading() }, style = if (showDescriptions) Type.pageTitle else Type.sectionTitle)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The title and the bird stay in sight while the list moves. Where there is little room they go with it.
        val stays = !tightKeyboard && maxHeight >= 320.dp + 80.dp * LocalDensity.current.fontScale
        Column(Modifier.fillMaxSize()) {
            if (stays) title(Modifier.padding(top = Space.small, bottom = Space.compact))
            MoreList(entries, title.takeUnless { stays }, disabled, meetingsSelected, meetingsUnsaved, meetings, onOpen, tightKeyboard, compact)
        }
    }
}

/** @param title the heading, where it moves with the list. */
@Composable
private fun ColumnScope.MoreList(
    entries: List<DirectoryEntry>, title: (@Composable (Modifier) -> Unit)?, disabled: Boolean, meetingsSelected: Boolean, meetingsUnsaved: Boolean,
    meetings: () -> Unit, onOpen: (DirectoryEntry) -> Unit, tightKeyboard: Boolean, compact: Boolean,
) {
    val showDescriptions = !tightKeyboard && !compact
    LazyColumn(
        contentPadding = PaddingValues(bottom = Space.large),
        modifier = Modifier.weight(1f).fillMaxWidth(),
    ) {
        item {
            Column(Modifier.padding(bottom = Space.small)) {
                title?.invoke(Modifier.padding(top = if (tightKeyboard) Space.compact else Space.small, bottom = if (showDescriptions) Space.compact else 0.dp))
                if (showDescriptions) {
                    SText("Open any part of Sovra. It shows up here, made for your phone.", Modifier.padding(horizontal = Space.compact), tone = TextTone.Secondary)
                }
            }
        }
        itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
            val isMeetings = entry.id == "meetings"
            val unsaved = isMeetings && meetingsUnsaved
            val selected = if (isMeetings) meetingsSelected else entry.active && !meetingsSelected
            // Keep the list anchored by destination, but replace the two rows whose
            // selection changed so a cached highlight cannot survive a page switch.
            key(selected) {
                GroupedRow(
                    title = entry.label,
                    subtitle = when {
                        unsaved -> "Not saved yet"
                        compact -> entry.badge
                        showDescriptions -> entry.subtitle
                        else -> null
                    },
                    enabled = !disabled,
                    subtitleTone = if (unsaved) TextTone.Warning else TextTone.Secondary,
                    hint = if (unsaved) "Go back to what you were writing" else "Open ${entry.label}",
                    icon = if (compact) null else pageIcon(entry.id.ifBlank { entry.label }),
                    chevron = !compact,
                    selected = selected,
                    badge = if (compact) null else entry.badge,
                    titleMaxLines = Int.MAX_VALUE,
                    subtitleMaxLines = Int.MAX_VALUE,
                    position = groupPosition(index, entries.size),
                    onClick = { if (isMeetings) meetings() else onOpen(entry) },
                )
            }
        }
        if (entries.size == 4) {
            item {
                Box(Modifier.padding(top = Space.small)) {
                    Card(subtle = true) {
                        SText("Open Sovra’s main window on your computer to see more pages here.", tone = TextTone.Secondary)
                    }
                }
            }
        }
    }
}

private fun isGroupedControl(item: PageItem): Boolean = item is PageItem.Action ||
    item is PageItem.Toggle ||
    item is PageItem.Choice ||
    item is PageItem.Field ||
    item is PageItem.Picker ||
    item is PageItem.Slider

private data class PositionedPageItem(
    val item: PageItem,
    val position: GroupPosition,
    val startsGroup: Boolean,
    val endsGroup: Boolean,
)

private fun positionPageItems(items: List<PageItem>): List<PositionedPageItem> = items.mapIndexed { index, item ->
    if (!isGroupedControl(item)) {
        PositionedPageItem(item, GroupPosition.Single, startsGroup = false, endsGroup = false)
    } else {
        val prevIsControl = index > 0 && isGroupedControl(items[index - 1])
        val nextIsControl = index < items.lastIndex && isGroupedControl(items[index + 1])
        val position = when {
            !prevIsControl && !nextIsControl -> GroupPosition.Single
            !prevIsControl -> GroupPosition.First
            !nextIsControl -> GroupPosition.Last
            else -> GroupPosition.Middle
        }
        PositionedPageItem(
            item = item,
            position = position,
            startsGroup = !prevIsControl,
            endsGroup = !nextIsControl,
        )
    }
}

/**
 * Lays out buttons side-by-side when every full label fits cleanly on one line, and
 * stacks them full-width when narrow or at large font sizes so words never wrap vertically.
 */
@Composable
private fun AdaptiveButtons(
    specs: List<Triple<String, ButtonVariant, Pair<Boolean, () -> Unit>>>,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = Space.small
        val horizontalPad = 24.dp // compact SButton horizontal padding (12dp * 2)
        val count = specs.size.coerceAtLeast(1)
        val cellPx = with(density) { ((maxWidth - gap * (count - 1)) / count - horizontalPad).toPx() }
        val fitsRow = cellPx > 0f && specs.all { (label, _, _) ->
            measurer.measure(AnnotatedString(label), Type.label).size.width <= cellPx
        }
        if (fitsRow) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                specs.forEach { (label, variant, state) ->
                    SButton(label, state.second, Modifier.weight(1f), variant = variant, compact = true, enabled = state.first)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
                specs.forEach { (label, variant, state) ->
                    SButton(label, state.second, Modifier.fillMaxWidth(), variant = variant, compact = true, enabled = state.first)
                }
            }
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
    backLabel: String? = "Back to everything in Sovra",
    onShowOptions: (() -> Unit)? = null,
    onStepSlider: (UiElement, String) -> Unit = { element, key ->
        store.launch {
            store.perform { client ->
                when (val focused = pressOnPage(client, element.ref())) {
                    is Outcome.Ok -> client.act(Intent.Key(key))
                    is Outcome.Failed -> focused
                }
            }
        }
    },
    isProjects: Boolean = false,
    onOpenMeetings: (() -> Unit)? = null,
    workspacePlugin: String? = null,
    onOpenWorkspace: (String) -> Unit = {},
    activeFieldTarget: String? = null,
    onActiveFieldChange: ((String?) -> Unit)? = null,
    tightKeyboard: Boolean = false,
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val storeState by store.state.collectAsState()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val headingLower = (read.title ?: opened)?.trim()?.lowercase().orEmpty()
    val mightHaveRecordings = headingLower in setOf("artifacts", "records", "projects") ||
        read.items.any { item ->
            item is PageItem.Action && item.element.label.orEmpty().let { l ->
                l.contains("play", ignoreCase = true) ||
                    l.contains("recording", ignoreCase = true) ||
                    l.contains(".wav", ignoreCase = true) ||
                    l.contains(".mp3", ignoreCase = true) ||
                    l.contains(".m4a", ignoreCase = true) ||
                    l.contains(".ogg", ignoreCase = true)
            }
        }
    var libraryRecordings by remember(headingLower) { mutableStateOf<List<MediaLibraryRow>>(emptyList()) }
    var activeRecordingViewer by remember { mutableStateOf<ChatMediaItem?>(null) }
    LaunchedEffect(mightHaveRecordings, disabled, headingLower) {
        if (!disabled && mightHaveRecordings) {
            when (val res = store.library()) {
                is Outcome.Ok -> libraryRecordings = res.value.filter { it.recording != null }
                is Outcome.Failed -> Unit
            }
        }
    }
    fun matchRecording(element: UiElement): ChatMediaItem? {
        if (libraryRecordings.isEmpty()) return null
        val raw = element.label?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val normalized = raw
            .removePrefix("Play ")
            .removePrefix("Open ")
            .removePrefix("Listen to ")
            .trim()
        val hit = libraryRecordings.firstOrNull { row ->
            val rec = row.recording ?: return@firstOrNull false
            rec.name.equals(raw, ignoreCase = true) ||
                rec.name.equals(normalized, ignoreCase = true) ||
                row.title.equals(raw, ignoreCase = true) ||
                row.title.equals(normalized, ignoreCase = true) ||
                (raw.contains(rec.name, ignoreCase = true) && rec.name.length >= 6) ||
                (raw.contains(row.title, ignoreCase = true) && row.title.length >= 8)
        } ?: return null
        val rec = hit.recording ?: return null
        val projectId = hit.origin ?: hit.projects.firstOrNull() ?: return null
        return rec.toMediaItem(projectId = projectId, title = hit.title, id = hit.id)
    }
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
    var localFieldTarget by remember { mutableStateOf<String?>(null) }
    val selectedFieldTarget = if (onActiveFieldChange != null) activeFieldTarget else localFieldTarget
    val setSelectedFieldTarget: (String?) -> Unit = { next ->
        if (onActiveFieldChange != null) onActiveFieldChange(next) else localFieldTarget = next
    }
    val field = remember(selectedFieldTarget, read) {
        selectedFieldTarget?.let { target ->
            read.items.filterIsInstance<PageItem.Field>().firstOrNull { it.element.target == target }?.element
        }
    }
    val typing = remember { FocusRequester() }
    // The typing bar takes the keyboard as soon as a box is chosen.
    LaunchedEffect(field?.target) { if (field != null) runCatching { typing.requestFocus() } }
    // Another page (or the same page without that box) leaves nothing to type into.
    LaunchedEffect(read, selectedFieldTarget) {
        if (selectedFieldTarget != null && read.items.none { it.key == selectedFieldTarget }) {
            setSelectedFieldTarget(null)
        }
    }

    val closeChoices: () -> Unit = { store.launch { store.perform { closeChooser(it) } } }
    val headingText = page.title ?: opened ?: "Sovra"
    val showProjectsMeetings = (isProjects || (page.title ?: opened)?.trim().equals("Projects", ignoreCase = true)) && onOpenMeetings != null
    val optionsAction = onShowOptions

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (tightKeyboard) Space.compact else Space.small)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val optionsLabel = "Options"
            val optionsWidth = with(density) { measurer.measure(AnnotatedString(optionsLabel), Type.label).size.width.toDp() + 24.dp }
            val birdRoom = if (LocalBird.current != null) Layout.control + Space.compact else 0.dp
            val stackOptions = optionsAction != null && maxWidth < Layout.control + optionsWidth + birdRoom + 140.dp
            val backAction: () -> Unit = { if (page.chooser != null) closeChoices() else onBack() }
            if (optionsAction != null && stackOptions) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                    PageHeading(back = { if (backLabel != null) IconAction(SovraIcons.Back, backLabel, backAction, enabled = !disabled) }) {
                        SText(headingText, Modifier.semantics { heading() }, style = Type.sectionTitle)
                    }
                    SButton(optionsLabel, optionsAction, Modifier.align(Alignment.End), compact = true, variant = ButtonVariant.Ghost, enabled = !disabled)
                }
            } else {
                PageHeading(
                    // Back first closes an open list of choices, as Escape does on the computer.
                    back = { if (backLabel != null) IconAction(SovraIcons.Back, backLabel, backAction, enabled = !disabled) },
                    buttons = {
                        if (optionsAction != null) {
                            SButton(optionsLabel, optionsAction, compact = true, variant = ButtonVariant.Ghost, enabled = !disabled)
                        }
                    },
                ) { SText(headingText, Modifier.semantics { heading() }, style = Type.sectionTitle) }
            }
        }
        val chooser = page.chooser
        if (chooser != null) {
            ChooserView(store, chooser, disabled, press, onCancel = closeChoices, modifier = Modifier.weight(1f))
        } else {
            val positioned = remember(page.items) { positionPageItems(page.items) }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = Space.large),
            ) {
                if (workspacePlugin != null && !tightKeyboard) {
                    item(key = "workspace-banner") {
                        Box(Modifier.padding(bottom = Space.small)) {
                            Card(Modifier.fillMaxWidth()) {
                                SText(
                                    "A plugin workspace is open on your computer.",
                                    style = Type.caption,
                                    tone = TextTone.Secondary,
                                )
                                SButton(
                                    "Open workspace here",
                                    { onOpenWorkspace(workspacePlugin) },
                                    Modifier.fillMaxWidth(),
                                    variant = ButtonVariant.Primary,
                                    compact = true,
                                    enabled = !disabled,
                                )
                            }
                        }
                    }
                }
                if (showProjectsMeetings && onOpenMeetings != null) {
                    item(key = "project-meetings") {
                        Box(Modifier.padding(bottom = Space.small)) {
                            GroupedRow(
                                title = "Project meetings",
                                subtitle = if (tightKeyboard) null else "Take notes on this phone",
                                enabled = !disabled,
                                icon = SovraIcons.Calendar,
                                chevron = true,
                                titleMaxLines = Int.MAX_VALUE,
                                subtitleMaxLines = Int.MAX_VALUE,
                                position = GroupPosition.Single,
                                onClick = onOpenMeetings,
                            )
                        }
                    }
                }
                if (page.items.isEmpty()) {
                    item { SText("Nothing to show on this page yet.", Modifier.padding(Space.small), tone = TextTone.Secondary) }
                }
                itemsIndexed(positioned, key = { _, entry -> entry.item.key }) { _, entry ->
                    val item = entry.item
                    val groupPad = Modifier.padding(
                        top = if (entry.startsGroup) Space.small else 0.dp,
                        bottom = if (entry.endsGroup) Space.compact else 0.dp,
                    )
                    when (item) {
                        is PageItem.Heading -> SText(
                            item.text,
                            Modifier.padding(top = Space.medium, bottom = Space.snug, start = Space.small).semantics { heading() },
                            style = Type.label,
                            tone = TextTone.Secondary,
                        )
                        is PageItem.Text -> SText(
                            item.text,
                            Modifier.padding(horizontal = Space.small, vertical = Space.compact),
                            style = Type.caption,
                            tone = TextTone.Secondary,
                        )
                        is PageItem.Alert -> Box(Modifier.padding(vertical = Space.small)) {
                            NoticeBanner(Tone.Warning, item.text)
                        }
                        is PageItem.Slider -> SliderRow(
                            element = item.element,
                            disabled = disabled,
                            position = entry.position,
                            modifier = groupPad,
                            onDecrease = { onStepSlider(item.element, "left") },
                            onIncrease = { onStepSlider(item.element, "right") },
                        )
                        is PageItem.Action -> {
                            val recording = matchRecording(item.element)
                            ControlRow(
                                item.element.describe(),
                                item.element,
                                disabled,
                                subtitle = if (recording != null) "Plays on this phone" else null,
                                position = entry.position,
                                modifier = groupPad,
                                onClick = {
                                    if (recording != null) {
                                        activeRecordingViewer = recording
                                        if (recording.mediaKind == ChatMediaKind.Audio) {
                                            val cache = MediaCache.get(context)
                                            val deviceId = storeState.desktop?.address?.device
                                            val player = PhoneAudioPlayer.shared(context)
                                            store.launch {
                                                when (val cached = cache.getOrFetch(store, deviceId, recording)) {
                                                    is Outcome.Ok -> player.playFile(
                                                        key = recording.id,
                                                        title = recording.title,
                                                        file = cached.value.file,
                                                        fallbackDurationMs = cached.value.durationMs ?: recording.durationMs ?: 0L,
                                                    )
                                                    is Outcome.Failed -> Unit
                                                }
                                            }
                                        }
                                    } else {
                                        press(item.element)
                                    }
                                },
                            ) {
                                SIcon(
                                    if (recording != null) SovraIcons.Play else SovraIcons.Chevron,
                                    null,
                                    tint = if (recording != null) p.link else p.mutedText,
                                    size = 18.dp,
                                )
                            }
                        }
                        is PageItem.Toggle -> ControlRow(
                            item.element.describe(), item.element, disabled,
                            position = entry.position, modifier = groupPad,
                            onClick = { press(item.element) },
                        ) {
                            Switch(
                                item.on, { press(item.element) },
                                enabled = !disabled && item.element.disabled != true,
                                colors = SwitchDefaults.colors(checkedTrackColor = p.primary, uncheckedTrackColor = p.surfaceContainerHighest),
                            )
                        }
                        // The row says it is the chosen one; a described tick would replace its name.
                        is PageItem.Choice -> ControlRow(
                            item.element.describe(), item.element, disabled, selected = item.chosen,
                            position = entry.position,
                            modifier = groupPad.semantics { selected = item.chosen },
                            onClick = { press(item.element) },
                        ) {
                            if (item.chosen) SIcon(SovraIcons.Check, null, tint = p.link, size = 20.dp)
                        }
                        is PageItem.Field -> ControlRow(
                            item.element.describe(), item.element, disabled, subtitle = "Tap to type",
                            position = entry.position, modifier = groupPad,
                            onClick = {
                                press(item.element)
                                setSelectedFieldTarget(item.element.target)
                            },
                        ) { SIcon(SovraIcons.Keyboard, null, tint = p.link, size = 20.dp) }
                        is PageItem.Picker -> ControlRow(
                            item.name,
                            item.element,
                            disabled,
                            subtitle = if (item.element.disabled == true) item.value else (item.value ?: "Tap to choose"),
                            position = entry.position,
                            modifier = groupPad.semantics { stateDescription = item.value.orEmpty() },
                            onClick = { press(item.element) },
                        ) { SIcon(SovraIcons.Chevron, null, Modifier.rotate(90f), tint = p.link, size = 18.dp) }
                        is PageItem.Break -> VSpace(Space.medium)
                    }
                }
                page.scroll?.let { region ->
                    item {
                        Box(Modifier.padding(top = Space.small)) {
                            AdaptiveButtons(
                                listOf(
                                    Triple("Back up", ButtonVariant.Ghost, !disabled to { onScroll(region, 5) }),
                                    Triple("Show more", ButtonVariant.Secondary, !disabled to { onScroll(region, -5) }),
                                ),
                            )
                        }
                    }
                }
            }
        }

        field?.takeIf { page.chooser == null }?.let { target ->
            val isPassword = target.role == "PasswordInput"
            val isMultiline = target.role == "MultilineTextInput"
            var text by remember(target.target) {
                mutableStateOf(if (isPassword) "" else store.moreFields[target.target].orEmpty())
            }
            val updateText: (String) -> Unit = { next ->
                text = next
                if (!isPassword) {
                    if (next.isEmpty()) store.moreFields.remove(target.target) else store.moreFields[target.target] = next
                }
            }
            val doType: () -> Unit = {
                val words = text
                if (words.isNotEmpty()) {
                    store.launch {
                        if (store.perform { fillField(it, target.ref(), words) }) updateText("")
                    }
                }
            }
            val doClear: () -> Unit = {
                store.launch {
                    if (store.perform { fillField(it, target.ref(), "") }) updateText("")
                }
            }
            val doSubmit: () -> Unit = {
                val words = text
                store.launch {
                    val ok = store.perform { client ->
                        if (words.isNotBlank()) {
                            when (val filled = fillField(client, target.ref(), words)) {
                                is Outcome.Ok -> client.act(Intent.Key("enter"))
                                is Outcome.Failed -> filled
                            }
                        } else {
                            client.act(Intent.Key("enter"))
                        }
                    }
                    if (ok && words.isNotBlank()) updateText("")
                }
            }
            val hideKeyboard: () -> Unit = {
                keyboardController?.hide()
                focusManager.clearFocus()
            }
            val shape = RoundedCornerShape(Radius.panel)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(p.surfaceContainerLow)
                    .padding(if (tightKeyboard) Space.compact else Space.small),
                verticalArrangement = Arrangement.spacedBy(if (tightKeyboard) Space.compact else Space.small),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
                    SText(
                        "Typing into “${target.describe()}”",
                        Modifier.weight(1f).padding(start = Space.compact),
                        style = Type.caption,
                        tone = TextTone.Secondary,
                    )
                    IconAction(SovraIcons.Keyboard, "Hide keyboard", hideKeyboard, size = Layout.control)
                    IconAction(SovraIcons.Close, "Stop typing", { setSelectedFieldTarget(null) }, size = Layout.control)
                }
                val box = RoundedCornerShape(Radius.control)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = Layout.control)
                        .typingBox(p, box, p.canvas)
                        .padding(horizontal = 12.dp, vertical = if (isMultiline) Space.small else 0.dp),
                    contentAlignment = if (isMultiline) Alignment.TopStart else Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) SText("Write here", tone = TextTone.Muted)
                    BasicTextField(
                        value = text,
                        onValueChange = updateText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(typing)
                            .semantics { contentDescription = "Text for ${target.describe()} on your computer" },
                        singleLine = !isMultiline,
                        maxLines = if (isMultiline) 5 else 1,
                        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = !isPassword,
                            keyboardType = if (isPassword) KeyboardType.Password else KeyboardType.Text,
                            imeAction = if (isMultiline) ImeAction.Default else ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { if (!disabled) doSubmit() }),
                        textStyle = Type.body.copy(color = p.text),
                        cursorBrush = SolidColor(p.ring),
                    )
                }
                AdaptiveButtons(
                    listOf(
                        Triple("Type", ButtonVariant.Secondary, (!disabled && text.isNotEmpty()) to doType),
                        Triple("Clear", ButtonVariant.Ghost, (!disabled) to doClear),
                        Triple(if (text.isNotBlank()) "Submit" else "Enter", ButtonVariant.Primary, (!disabled) to doSubmit),
                    ),
                )
            }
        }
    }
    activeRecordingViewer?.let { recItem ->
        FullScreenMediaViewer(
            store = store,
            deviceId = storeState.desktop?.address?.device,
            item = recItem,
            onClose = { activeRecordingViewer = null },
        )
    }
}

/** A slider control adjusted via 48 dp decrement/increment buttons (click + arrow keys). */
@Composable
private fun SliderRow(
    element: UiElement,
    disabled: Boolean,
    position: GroupPosition = GroupPosition.Single,
    modifier: Modifier = Modifier,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = groupShape(position)
    val off = element.disabled == true
    val title = tidyLabel(element.describe())
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surfaceContainerLow),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control + 8.dp)
                .alpha(if (off) 0.5f else 1f)
                .padding(start = Space.medium, end = Space.small, top = Space.small, bottom = Space.small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            Column(Modifier.weight(1f)) {
                SText(title, style = Type.label)
                if (off) SText("Not available right now", style = Type.caption, tone = TextTone.Muted)
            }
            IconAction(SovraIcons.Minus, "Decrease $title", onDecrease, enabled = !disabled && !off, background = p.surfaceContainerHigh, tint = p.text, size = Layout.control)
            IconAction(SovraIcons.Add, "Increase $title", onIncrease, enabled = !disabled && !off, background = p.surfaceContainerHigh, tint = p.text, size = Layout.control)
        }
    }
}

/** One control on a page as a seamless inset-grouped row with a 48 dp minimum touch target. */
@Composable
private fun ControlRow(
    title: String,
    element: UiElement,
    disabled: Boolean,
    subtitle: String? = null,
    selected: Boolean = false,
    position: GroupPosition = GroupPosition.Single,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    val shape = groupShape(position)
    val off = element.disabled == true
    val label = tidyLabel(title)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) p.selection else p.surfaceContainerLow),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Layout.control + 8.dp)
                .alpha(if (off) 0.5f else 1f)
                .clickable(enabled = !disabled && !off, role = Role.Button, onClickLabel = label, onClick = onClick)
                .padding(horizontal = Space.medium, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SText(label, style = Type.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                val note = when {
                    off && !subtitle.isNullOrBlank() -> "$subtitle · Not available right now"
                    off -> "Not available right now"
                    else -> subtitle
                }
                note?.let { SText(it, style = Type.caption, tone = TextTone.Muted) }
            }
            trailing()
        }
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
    // The most choices this list has named here. Narrowed to nothing it is still a list to look through: a name
    // typed blindly there would take the first match, which nobody has seen.
    var most by rememberSaveable { mutableStateOf(chooser.name to 0) }
    if (most.first != chooser.name || chooser.options.size > most.second) most = chooser.name to chooser.options.size
    val named = most.second > 0
    // A long list (many AIs) gets a box that narrows it on the computer. It keeps the box when few are left.
    val searchable = chooser.search != null && (chooser.options.isEmpty() || most.second >= LONG_LIST)
    var submitting by remember(chooser.name) { mutableStateOf(false) }
    val submit = submit@{
        val text = words
        // The Search key of the keyboard is never off as a button is. Two at once type over each other there.
        if (text.isBlank() || disabled || submitting || store.state.value.working) return@submit
        val search = chooser.search
        if (named && search == null) return@submit
        // Lock before launch. Opening the client can suspend before the store sets working.
        submitting = true
        store.launch {
            try {
                val accepted = store.perform {
                    if (named && search != null) typeInto(it, search, text) else typeChoice(it, text)
                }
                if (accepted && words == text) words = ""
            } finally {
                submitting = false
            }
        }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SText(chooser.name, Modifier.semantics { heading() }, style = Type.label)
        chooser.value?.let { SText("Now: $it", style = Type.caption, tone = TextTone.Secondary) }
        if (searchable) {
            SText(
                if (!named) "Type the choice you want, or the start of it. The list of choices is open on your computer."
                else "Too many to show at once? Type part of a name to narrow the list.",
                style = Type.caption, tone = TextTone.Secondary,
            )
            SearchBox(
                words, { words = it },
                if (!named) "For example: ${chooser.value ?: "the name"}" else "Find a choice",
                onSearch = submit,
            )
        }
        if (named && chooser.options.isEmpty()) {
            SText(
                "No choice matches that. Try another part of the name.",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                tone = TextTone.Secondary,
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(chooser.options, key = { _, option -> option.element.target }) { index, option ->
                ControlRow(
                    option.label, option.element, disabled, selected = option.chosen,
                    position = groupPosition(index, chooser.options.size),
                    modifier = Modifier.semantics { selected = option.chosen },
                    onClick = { press(option.element) },
                ) { if (option.chosen) SIcon(SovraIcons.Check, null, tint = p.link, size = 20.dp) }
            }
        }
        if (!named) {
            AdaptiveButtons(
                listOf(
                    Triple("Cancel", ButtonVariant.Ghost, !disabled to onCancel),
                    Triple("Choose", ButtonVariant.Primary, (!disabled && !submitting && words.isNotBlank()) to submit),
                ),
            )
        } else {
            SButton("Cancel", onCancel, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost, enabled = !disabled)
        }
    }
}
