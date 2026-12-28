/*
 * Every coding agent on the computer in one place: who needs you first, then what could
 * not finish, what is done and what is still going. Each card can be answered, messaged,
 * stopped or opened without leaving the list.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.AgentDrafts
import ai.sovra.remote.data.AgentsState
import ai.sovra.remote.data.FailedStart
import ai.sovra.remote.data.NewAgentForm
import ai.sovra.remote.data.Notice
import ai.sovra.remote.data.PendingStart
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.startMark
import ai.sovra.remote.protocol.AgentAsk
import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentCard
import ai.sovra.remote.protocol.AgentFilter
import ai.sovra.remote.protocol.AgentReply
import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.AgentState
import ai.sovra.remote.protocol.AskQuestion
import ai.sovra.remote.protocol.Blocked
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.agentSections
import ai.sovra.remote.protocol.agentsIn
import ai.sovra.remote.protocol.availableProviders
import ai.sovra.remote.protocol.filterAgents
import ai.sovra.remote.protocol.folderOf
import ai.sovra.remote.protocol.projectLabel
import ai.sovra.remote.protocol.providerLabel
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** "just now", "5 min", "2 h", "3 days": how long ago, in as few words as a card has room for. */
fun ago(thenMs: Long, nowMs: Long): String {
    val minutes = (nowMs - thenMs).coerceAtLeast(0) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min"
        minutes < 24 * 60 -> "${minutes / 60} h"
        minutes < 48 * 60 -> "1 day"
        else -> "${minutes / (24 * 60)} days"
    }
}

/** The counts under the title, or what to do when there is nothing to count. */
fun agentsSummary(board: AgentBoard): String = when {
    board.needsYou > 0 && board.working > 0 -> "${needing(board.needsYou)} · ${board.working} working"
    board.needsYou > 0 -> needing(board.needsYou)
    board.working > 0 -> "${board.working} working"
    board.total > 0 -> "Nothing is running"
    else -> "No sessions yet"
}

private fun needing(count: Long) = if (count == 1L) "1 needs you" else "$count need you"

/** Breakpoint where Sessions shifts from single column to a crease-safe 2-column grid. */
private val TWO_COLUMN_WIDTH = 620.dp

/**
 * @param focus the agent a tapped notification is about: brought into view and outlined.
 * @param onOpened the agent was opened on the computer; show Code.
 * @param windowClosed Sovra's window is closed on the computer: everything here works but Open, which needs it and says so.
 * @param away why the buttons wait while the computer does not answer, over the list from before; null while it answers.
 * @param awayEmpty the same, for when there is no list from before to show.
 */
@Composable
fun AgentsScreen(
    store: RemoteStore,
    live: Boolean,
    focus: String?,
    onBack: () -> Unit,
    onOpened: () -> Unit,
    alerts: @Composable () -> Unit = {},
    windowClosed: Boolean = false,
    away: String? = null,
    awayEmpty: String? = away,
) {
    val state by store.agents.state.collectAsState()
    var starting by rememberSaveable { mutableStateOf(false) }
    // Choosing a folder: for the agent being written, or to open as a project.
    var browsing by rememberSaveable { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    // The New session form, starts that did not finish, and what was written or sent to an
    // agent are kept with the computer's agents, not here: they outlive this page.
    val drafts by store.agents.drafts.collectAsState()
    val opened = drafts.project
    var git by rememberSaveable(opened, focus) { mutableStateOf(false) }
    BackHandler { if (starting) starting = false else onBack() }
    DisposableEffect(store) {
        store.agents.watching = true
        onDispose { store.agents.watching = false }
    }
    val board = state.board
    // A notification must reach its question even when a different project is showing.
    var revealed by remember(focus) { mutableStateOf(false) }
    LaunchedEffect(focus, board) {
        if (focus != null && board != null && !revealed) {
            val agent = board.agents.firstOrNull { it.id == focus } ?: return@LaunchedEffect
            if (opened != null) store.agents.showProject(board.folderOf(agent))
            revealed = true
        }
    }
    if (git && board?.gitAvailable == true && opened != null && board.projects.any { it.folder == opened }) {
        return ProjectGitPage(store, board, opened, live, away) { git = false }
    }
    if (browsing && !starting) return FolderPicker(store, live, madeLater = false, onClose = { browsing = false }) { chosen ->
        when (val result = store.ask(AgentRequest.OpenProject(chosen.folder.path, chosen.newFolder))) {
            is Outcome.Failed -> result.message
            is Outcome.Ok -> {
                browsing = false
                store.agents.showProject(chosen.path)
                store.setNotice(Notice(Tone.Success, "“${chosen.newFolder ?: chosen.folder.name}” is open on your computer. Tap New session to start work in it."))
                null
            }
        }
    }
    val visible = remember(board, opened) { board?.agentsIn(opened).orEmpty() }
    val density = LocalDensity.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (!browsing) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stackedHeader = maxWidth < 380.dp || density.fontScale >= 1.3f
                Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.compact),
                    ) {
                        IconAction(
                            SovraIcons.Back,
                            if (starting) "Back to sessions" else "Back",
                            { if (starting) starting = false else onBack() },
                        )
                        Column(Modifier.weight(1f)) {
                            SText(
                                if (starting) "New session" else "Sessions",
                                Modifier.semantics { heading() },
                                style = Type.sectionTitle,
                                maxLines = 1,
                            )
                            // Said aloud when it changes, so a new "needs you" is heard while on this page.
                            if (!starting && board != null) SText(
                                if (opened == null) agentsSummary(board) else sessionCount(visible.size),
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = Type.caption,
                                tone = TextTone.Secondary,
                                maxLines = 1,
                            )
                        }
                        if (!starting && board != null) {
                            IconAction(
                                SovraIcons.Refresh,
                                "Refresh sessions",
                                {
                                    if (!refreshing) {
                                        refreshing = true
                                        store.launch {
                                            try {
                                                store.pullScreen()
                                            } finally {
                                                refreshing = false
                                            }
                                        }
                                    }
                                },
                                enabled = live && !refreshing,
                            )
                            if (!stackedHeader) {
                                SButton(
                                    "New session",
                                    { starting = true },
                                    variant = ButtonVariant.Primary,
                                    compact = true,
                                    enabled = live,
                                    pill = true,
                                )
                            }
                        }
                    }
                    if (!starting && board != null && stackedHeader) {
                        SButton(
                            "New session",
                            { starting = true },
                            Modifier.fillMaxWidth(),
                            variant = ButtonVariant.Primary,
                            enabled = live,
                            pill = true,
                        )
                    }
                }
            }
        }
        if (away != null && board != null && !browsing) NoticeBanner(Tone.Warning, away)
        when {
            board == null -> NoBoard(state, awayEmpty)
            starting -> NewAgent(store, state, board, drafts.form, opened, live, browsing, { browsing = it }) { folder ->
                store.agents.showProject(folder)
                starting = false
            }
            else -> AgentList(
                store = store,
                state = state,
                board = board,
                drafts = drafts,
                live = live,
                focus = focus,
                windowClosed = windowClosed,
                onOpened = onOpened,
                visible = visible,
                opened = opened,
                select = store.agents::showProject,
                onOpenProject = { browsing = true },
                openGit = { git = true },
            ) {
                alerts()
                for (failed in drafts.failed) StartFailed(
                    failed,
                    onAgain = { store.agents.tryAgain(failed); starting = true },
                    onDismiss = { store.agents.dismiss(failed) },
                )
            }
        }
    }
}

@Composable
private fun NoBoard(state: AgentsState, away: String?) {
    Column(
        Modifier.fillMaxSize().padding(Space.large),
        verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val centred = Type.body.copy(textAlign = TextAlign.Center)
        when {
            state.agentsTooOld -> {
                SIcon(SovraIcons.Computer, null, tint = LocalPalette.current.link, size = 36.dp)
                SText("Update Sovra on your computer", style = Type.sectionTitle.copy(textAlign = TextAlign.Center))
                SText("Sovra on your computer can’t show sessions on a phone yet. Update it, then open this page again. Code still works as before.", style = centred, tone = TextTone.Secondary)
            }
            state.problem != null -> SText(state.problem, style = centred, tone = TextTone.Secondary)
            // Nothing is being read, so no spinner: it would turn for ever.
            away != null -> SText(away, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = centred, tone = TextTone.Secondary)
            else -> {
                CircularProgressIndicator(color = LocalPalette.current.ring)
                SText(LOOKING_AT_AGENTS, style = centred, tone = TextTone.Secondary)
            }
        }
    }
}

internal fun sessionCount(count: Int) = if (count == 1) "1 session" else "$count sessions"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProjectSwitcher(
    board: AgentBoard, opened: String?, visible: List<AgentCard>, live: Boolean, select: (String?) -> Unit, openFolder: () -> Unit, openGit: () -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val current = board.projects.firstOrNull { it.folder == opened }
    val label = current?.let(board::projectLabel) ?: opened ?: "All projects"
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (board.projects.isNotEmpty() || opened != null) {
            val p = LocalPalette.current
            val shape = RoundedCornerShape(Radius.control)
            Row(
                Modifier.heightIn(min = Layout.control).clip(shape).background(p.surfaceContainerLow).border(0.5.dp, p.hairline, shape)
                    .clickable(role = Role.Button) { choosing = true }
                    .semantics { contentDescription = "Switch project, $label" }
                    .padding(horizontal = 14.dp, vertical = Space.compact),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                SIcon(SovraIcons.Folder, null, tint = p.link, size = 16.dp)
                SText(shortened(label, 36), Modifier.weight(1f, fill = false), style = Type.label)
                SIcon(SovraIcons.Chevron, null, Modifier.rotate(90f), tint = p.mutedText, size = 16.dp)
            }
        }
        if (current != null && board.gitAvailable) {
            SButton("Git", openGit, compact = true, enabled = live, hint = "Review branches and worktrees for ${current.name}")
        }
        SButton("New project", openFolder, compact = true, enabled = live, hint = "Choose or create a folder on your computer")
    }
    if (opened != null) {
        val elsewhere = board.needsYou - visible.count { it.state == AgentState.NeedsYou }
        if (elsewhere > 0) SButton("${needing(elsewhere)} elsewhere · See all", { select(null) }, variant = ButtonVariant.Ghost)
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { SText("Switch project", style = Type.sectionTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                ProjectOption("All projects", agentsSummary(board), opened == null) { select(null); choosing = false }
                for (project in board.projects) {
                    val cards = board.agentsIn(project.folder)
                    val waiting = cards.count { it.state == AgentState.NeedsYou }
                    val detail = listOfNotNull(
                        project.folder.takeUnless { it == project.name },
                        sessionCount(cards.size),
                        if (waiting > 0) needing(waiting.toLong()) else null,
                    ).joinToString(" · ")
                    ProjectOption(project.name, detail, project.folder == opened) { select(project.folder); choosing = false }
                }
            }
        },
        confirmButton = { SButton("Close", { choosing = false }, variant = ButtonVariant.Ghost) },
    )
}

@Composable
internal fun ProjectOption(label: String, detail: String, current: Boolean, choose: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = Layout.control).clip(RoundedCornerShape(Radius.control))
            .background(if (current) p.selection else p.surfaceContainerLow)
            .clickable(role = Role.RadioButton, onClick = choose).semantics { selected = current }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            SText(label, style = Type.label)
            SText(detail, style = Type.caption, tone = TextTone.Secondary)
        }
        if (current) SIcon(SovraIcons.Check, null, tint = p.link, size = 16.dp)
    }
}

@Composable
private fun FilterPill(label: String, active: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.pill)
    Box(
        Modifier
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(if (active) p.selection else p.surfaceContainerLow)
            .border(0.5.dp, if (active) p.ring.copy(alpha = 0.55f) else p.hairline, shape)
            .clickable(role = Role.Tab, onClickLabel = label, onClick = onClick)
            .semantics { selected = active; contentDescription = label }
            .padding(horizontal = 14.dp, vertical = Space.small),
        contentAlignment = Alignment.Center,
    ) {
        SText(
            label,
            style = Type.label,
            tone = if (active) TextTone.Link else TextTone.Secondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun ProviderBadge(helper: String) {
    val p = LocalPalette.current
    val name = providerLabel(helper)
    Box(
        Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(p.surfaceContainerHigh)
            .padding(horizontal = Space.small, vertical = 3.dp),
    ) {
        SText(name, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Secondary, maxLines = 1)
    }
}

@Composable
private fun AgentList(
    store: RemoteStore,
    state: AgentsState,
    board: AgentBoard,
    drafts: AgentDrafts,
    live: Boolean,
    focus: String?,
    windowClosed: Boolean,
    onOpened: () -> Unit,
    visible: List<AgentCard>,
    opened: String?,
    select: (String?) -> Unit,
    onOpenProject: () -> Unit,
    openGit: () -> Unit,
    alerts: @Composable () -> Unit,
) {
    var query by rememberSaveable(opened) { mutableStateOf("") }
    var statusFilterName by rememberSaveable { mutableStateOf(AgentFilter.ALL.name) }
    var selectedProvider by rememberSaveable { mutableStateOf<String?>(null) }
    val statusFilter = AgentFilter.entries.firstOrNull { it.name == statusFilterName } ?: AgentFilter.ALL
    val providers = remember(visible) { availableProviders(visible) }
    val activeProvider = selectedProvider?.takeIf { sel -> providers.any { it.equals(sel, ignoreCase = true) } }
    val filtered = remember(visible, statusFilter, activeProvider, query) {
        filterAgents(visible, statusFilter, activeProvider, query)
    }
    val groups = remember(filtered) { agentSections(filtered) }
    val list = rememberLazyListState()
    val now = rememberNow(everyMs = 30_000) // labels change once a minute
    val hasActiveFilter = statusFilter != AgentFilter.ALL || activeProvider != null || query.isNotBlank()

    // Ensure a notification target is never hidden behind local filters.
    LaunchedEffect(focus) {
        if (focus != null) {
            query = ""
            statusFilterName = AgentFilter.ALL.name
            selectedProvider = null
        }
    }

    PullToUpdate(onUpdate = { store.pullScreen() }, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = if (maxWidth >= TWO_COLUMN_WIDTH) 2 else 1
            val gutter = if (maxWidth >= 840.dp) 20.dp else 16.dp

            // Go to the agent a notification was about, once, when it is in the list.
            var found by rememberSaveable(focus) { mutableStateOf(false) }
            LaunchedEffect(focus, groups, columns) {
                if (focus == null || found) return@LaunchedEffect
                var index = 1 // the alerts & filters header item
                for (section in groups) {
                    val agents = section.agents
                    val at = agents.indexOfFirst { it.id == focus }
                    if (at >= 0) {
                        found = true
                        val rowOffset = if (columns == 2) at / 2 else at
                        list.animateScrollToItem(index + 1 + rowOffset)
                        return@LaunchedEffect
                    }
                    val rowCount = if (columns == 2) (agents.size + 1) / 2 else agents.size
                    index += rowCount + 1
                }
            }

            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = Space.large),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                item("alerts") {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        alerts()
                        state.problem?.let { NoticeBanner(Tone.Warning, it) }
                        ProjectSwitcher(board, opened, visible, live, select, onOpenProject, openGit)
                        if (visible.isNotEmpty() || hasActiveFilter) {
                            SearchBox(
                                value = query,
                                onChange = { query = it },
                                placeholder = "Search sessions, projects, branches…",
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(Space.small),
                            ) {
                                AgentFilter.entries.forEach { option ->
                                    FilterPill(
                                        label = filterCountLabel(option, visible),
                                        active = statusFilter == option,
                                        onClick = { statusFilterName = option.name },
                                    )
                                }
                            }
                            if (providers.size > 1) {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                                ) {
                                    FilterPill(
                                        label = "All helpers",
                                        active = activeProvider == null,
                                        onClick = { selectedProvider = null },
                                    )
                                    providers.forEach { provider ->
                                        FilterPill(
                                            label = provider,
                                            active = activeProvider.equals(provider, ignoreCase = true),
                                            onClick = {
                                                selectedProvider = if (activeProvider.equals(provider, ignoreCase = true)) null else provider
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (groups.isEmpty()) item("empty") {
                    if (visible.isNotEmpty() && hasActiveFilter) {
                        Card(Modifier.fillMaxWidth().padding(top = Space.small)) {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = Space.medium),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(Space.small),
                            ) {
                                SIcon(SovraIcons.Search, null, tint = LocalPalette.current.mutedText, size = 32.dp)
                                SText(
                                    emptyAgentsFilterNote(statusFilter, activeProvider, query),
                                    style = Type.body.copy(textAlign = TextAlign.Center),
                                    tone = TextTone.Secondary,
                                )
                                SButton(
                                    "Clear filters",
                                    {
                                        statusFilterName = AgentFilter.ALL.name
                                        selectedProvider = null
                                        query = ""
                                    },
                                    variant = ButtonVariant.Secondary,
                                    pill = true,
                                )
                            }
                        }
                    } else {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = Space.extra),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Space.small),
                        ) {
                            if (board.loading) {
                                CircularProgressIndicator(color = LocalPalette.current.ring)
                                SText("Your computer is reading its saved sessions…", tone = TextTone.Secondary)
                            } else {
                                SIcon(SovraIcons.Sessions, null, tint = LocalPalette.current.link, size = 36.dp)
                                SText(if (opened == null) "No sessions yet" else "No sessions here yet", style = Type.sectionTitle)
                                SText(
                                    "Tap New session and say what you want built. Each session will appear here.",
                                    style = Type.body.copy(textAlign = TextAlign.Center),
                                    tone = TextTone.Secondary,
                                )
                            }
                        }
                    }
                }
                for (section in groups) {
                    item(section.key) {
                        // A goal is the person's own words and may be long: it wraps, and is never cut.
                        SText(
                            section.title,
                            Modifier.padding(top = Space.small, start = Space.compact).semantics { heading() },
                            style = Type.label,
                            tone = TextTone.Secondary,
                        )
                    }
                    if (columns == 2) {
                        val rows = section.agents.chunked(2)
                        items(rows, key = { row -> "row:${section.key}:${row.joinToString(",") { it.id }}" }) { pair ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(gutter),
                                verticalAlignment = Alignment.Top,
                            ) {
                                pair.forEach { agent ->
                                    Box(Modifier.weight(1f)) {
                                        Agent(
                                            store = store,
                                            agent = agent,
                                            kept = drafts.messages[agent.id],
                                            sent = drafts.sent[agent.id]?.note,
                                            live = live,
                                            now = now,
                                            focused = agent.id == focus,
                                            windowClosed = windowClosed,
                                            onOpened = onOpened,
                                        )
                                    }
                                }
                                if (pair.size == 1) {
                                    Box(Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        items(section.agents, key = { "agent:${it.id}" }) { agent ->
                            Agent(
                                store = store,
                                agent = agent,
                                kept = drafts.messages[agent.id],
                                sent = drafts.sent[agent.id]?.note,
                                live = live,
                                now = now,
                                focused = agent.id == focus,
                                windowClosed = windowClosed,
                                onOpened = onOpened,
                            )
                        }
                    }
                }
                if (board.total > board.agents.size) item("more") {
                    SText(
                        "This list covers ${board.agents.size} of ${board.total} sessions across all projects. The rest are on your computer.",
                        style = Type.caption,
                        tone = TextTone.Muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun stateColor(state: AgentState) = LocalPalette.current.let { p ->
    when (state) {
        AgentState.NeedsYou -> p.warning
        AgentState.Stuck -> p.danger
        AgentState.Finished -> p.success
        AgentState.Working -> p.link
        AgentState.Quiet -> p.mutedText
    }
}

/** A start the computer accepted and then could not finish: its reason, and the way back to the words. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartFailed(failed: FailedStart, onAgain: () -> Unit, onDismiss: () -> Unit) {
    Card(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        SText(failed.title, Modifier.semantics { heading() }, style = Type.label, tone = TextTone.Warning)
        if (failed.reason.isNotBlank()) SText(failed.reason)
        SText("What you wrote and chose is kept.", style = Type.caption, tone = TextTone.Secondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            SButton("Try again", onAgain, variant = ButtonVariant.Primary, hint = "Open New session with what you wrote and chose")
            SButton("Dismiss", onDismiss, variant = ButtonVariant.Ghost, hint = "Put this aside and drop what you wrote")
        }
    }
}

@Composable
private fun AgentLocation(agent: AgentCard) {
    val summary = listOfNotNull(
        agent.project.ifBlank { null },
        when {
            agent.ownCopy -> "Own copy"
            agent.worktree != null -> "Worktree"
            else -> "Project folder"
        },
        agent.branch?.let { "Branch $it" },
        when (agent.filesChanged) { 0L -> null; 1L -> "1 file changed"; else -> "${agent.filesChanged} files changed" },
    ).joinToString(" · ")
    if (agent.projectFolder == null && agent.worktree == null) {
        SText(summary, style = Type.caption, tone = TextTone.Secondary)
        return
    }
    var expanded by rememberSaveable(agent.id) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Layout.control)
            .clip(RoundedCornerShape(Radius.button))
            .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide folder details" else "Show folder details") { expanded = !expanded }
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        SIcon(SovraIcons.Folder, null, tint = LocalPalette.current.link, size = 16.dp)
        SText(summary, Modifier.weight(1f), style = Type.caption, tone = TextTone.Link)
        SIcon(SovraIcons.Chevron, null, Modifier.rotate(if (expanded) 270f else 90f), tint = LocalPalette.current.link, size = 16.dp)
    }
    if (expanded) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.control))
                .background(LocalPalette.current.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = Space.small),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            agent.projectFolder?.let { SText("Project folder · $it", style = Type.caption.copy(fontFamily = FontFamily.Monospace)) }
            agent.worktree?.let { SText("Worktree · $it", style = Type.caption.copy(fontFamily = FontFamily.Monospace)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Agent(store: RemoteStore, agent: AgentCard, kept: String?, sent: String?, live: Boolean, now: Long, focused: Boolean, windowClosed: Boolean, onOpened: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    var sending by remember { mutableStateOf(false) }
    // A half-written message is kept with the agents, so it is still here after leaving the
    // page. The box itself holds what is typed: a field fed from elsewhere can drop letters.
    var writing by remember(agent.id) { mutableStateOf(kept != null) }
    var draft by remember(agent.id) { mutableStateOf(kept.orEmpty()) }
    var stopping by rememberSaveable(agent.id) { mutableStateOf(false) }
    var saving by rememberSaveable(agent.id) { mutableStateOf(false) }
    val copy = copyActions(agent)
    var bringing by remember(agent.id, agent.projectFolder, agent.worktree, agent.branch, copy.bringIn, live) { mutableStateOf(false) }
    val who = spoken(agent)
    val enabled = live && !sending
    val ask: (AgentRequest, (AgentReply) -> Unit) -> Unit = { request, then ->
        sending = true
        store.launch {
            val reply = try { store.agentReply(request) } finally { sending = false }
            if (reply != null) then(reply)
        }
    }
    // A slip beside Open and Message must not end a running agent: Stop asks first, as on iPhone.
    if (stopping) AlertDialog(
        onDismissRequest = { stopping = false },
        title = { SText(stopQuestion(agent), style = Type.sectionTitle) },
        // A long name at a large text size is taller than the dialog: it scrolls.
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { SText("“${agent.title}” stops where it is. What it has done so far stays, and you can message it to carry on.") } },
        confirmButton = { SButton("Stop", { stopping = false; ask(AgentRequest.Stop(agent.id)) {} }, variant = ButtonVariant.Danger, hint = "Stop ${agent.title} now", says = "Stop $who") },
        dismissButton = { SButton("Cancel", { stopping = false }, variant = ButtonVariant.Ghost, says = "Cancel, keep $who going") },
    )
    if (bringing && copy.bringIn) AlertDialog(
        onDismissRequest = { bringing = false },
        title = { SText("Bring these changes into the project?", style = Type.sectionTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                SText("This adds the work from “${agent.title}” to ${agent.projectFolder ?: agent.project.ifBlank { "the project folder" }}.")
                agent.branch?.let { SText("Branch $it", style = Type.caption) }
                SText("If the changes don’t fit, Sovra will explain what to do next.")
            }
        },
        confirmButton = {
            SButton("Bring in changes", { bringing = false; ask(AgentRequest.BringIn(agent.id)) {} }, variant = ButtonVariant.Primary, enabled = enabled)
        },
        dismissButton = { SButton("Cancel", { bringing = false }, variant = ButtonVariant.Ghost) },
    )
    // Saving changes the project's own history, so it asks first, in the computer's own words,
    // which list every file. Only the confirm button sends, and only the files it showed.
    val blocked = agent.blocked
    val question = blocked?.question
    if (saving && copy.save && question != null) AlertDialog(
        onDismissRequest = { saving = false },
        title = { SText(SAVE_QUESTION_TITLE, style = Type.sectionTitle) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { SText(question) } },
        confirmButton = {
            SButton(
                SAVE_CHANGES,
                { saving = false; ask(AgentRequest.SaveProjectChanges(agent.id, blocked.files)) {} },
                variant = ButtonVariant.Primary, hint = "Saves exactly these files on your computer", says = "$SAVE_CHANGES for $who",
            )
        },
        dismissButton = { SButton("Cancel", { saving = false }, variant = ButtonVariant.Ghost, hint = "Nothing is saved") },
    )
    Card(Modifier.fillMaxWidth().then(if (focused) Modifier.border(2.dp, p.ring, shape) else Modifier)) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            // A heading, so a screen reader can jump from agent to agent.
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SText(
                    numbered(agent),
                    Modifier.weight(1f).semantics { contentDescription = who; heading() },
                    style = Type.label,
                    maxLines = 3,
                )
                ProviderBadge(agent.helper)
            }
            val meta = listOfNotNull(agent.model, agent.thinking).joinToString(" · ")
            if (meta.isNotEmpty()) SText(meta, style = Type.caption, tone = TextTone.Muted)
            AgentLocation(agent)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                StatusDot(stateColor(agent.state))
                SText(stateLine(agent, now), Modifier.weight(1f), style = Type.caption, tone = TextTone.Secondary, maxLines = 1)
                if (sending) CircularProgressIndicator(Modifier.size(14.dp), color = p.ring, strokeWidth = 2.dp)
            }
        }
        // An ask says the same thing in full below.
        if (agent.asks.isEmpty() && agent.news.isNotBlank()) {
            // What the agent wrote is Markdown; what Sovra says it is doing is plain words.
            // An agent that could not finish says why in the danger colour.
            if (agent.newsIsLastWords) MarkdownBox(agent.news, "What $who said last")
            else SText(agent.news, tone = if (agent.state == AgentState.Stuck) TextTone.Danger else TextTone.Primary, maxLines = 6)
        }
        agent.plan?.let { (done, total) ->
            SText("Step $done of $total done", style = Type.caption, tone = TextTone.Secondary)
        }
        changingNowLine(agent)?.let { line ->
            // File names fit a small screen; a screen reader hears the full paths.
            val said = changingNowSpoken(agent) ?: line
            SText(line, Modifier.semantics { contentDescription = said }, style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
        }
        if (agent.sharedFiles > 0) {
            SText(
                if (agent.sharedFiles == 1L) "Another session is changing one of the same files." else "Another session is changing ${agent.sharedFiles} of the same files.",
                style = Type.caption, tone = TextTone.Warning,
            )
        }
        waitingLine(agent)?.let { counts ->
            Row(
                Modifier.semantics(mergeDescendants = true) { contentDescription = counts.replace(" · ", ", ") },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug),
            ) {
                SIcon(SovraIcons.Stack, null, tint = if (agent.held > 0) p.warning else p.link, size = 14.dp)
                SText(counts, Modifier.weight(1f), style = Type.caption, tone = TextTone.Secondary)
            }
        }
        agent.next?.let { next ->
            val box = RoundedCornerShape(Radius.control)
            val about = if (next.held) "$HELD_FOR_YOU to $who" else "$NEXT_MESSAGE to $who"
            val bg = if (next.held) p.warning.copy(alpha = if (p.dark) 0.14f else 0.09f) else p.surfaceContainerHigh
            Column(
                Modifier.fillMaxWidth().clip(box).background(bg).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SText(
                    if (next.held) HELD_FOR_YOU else NEXT_MESSAGE,
                    Modifier.semantics { heading() },
                    style = Type.caption.copy(fontWeight = FontWeight.SemiBold),
                    tone = if (next.held) TextTone.Warning else TextTone.Secondary,
                )
                MarkdownBox(next.text, about)
                SButton(
                    SEND_NOW,
                    // Kept as sent, so the card says it went, as after Message.
                    { ask(AgentRequest.SendWaiting(agent.id, next.id)) { reply -> store.agents.sent(agent, spokenMarkdown(next.text), reply) } },
                    variant = ButtonVariant.Primary, compact = true, enabled = enabled,
                    hint = if (agent.state == AgentState.Working) "It reads this at its next step" else "It starts on this now",
                    says = "$SEND_NOW, to $who",
                )
            }
        }
        for (waiting in agent.asks) {
            HorizontalDivider(thickness = 0.5.dp, color = p.hairline)
            when (waiting) {
                is AgentAsk.Step -> Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    SText(waiting.summary)
                    waiting.why?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
                    if (waiting.shortened) SText(shortenedStepNote(canOpen = !windowClosed), style = Type.caption, tone = TextTone.Warning)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        SButton("Allow", { ask(AgentRequest.Answer(agent.id, waiting.call, true)) {} }, variant = ButtonVariant.Primary, enabled = enabled, hint = "Allow this step once", says = "Allow, $who")
                        SButton("Don’t allow", { ask(AgentRequest.Answer(agent.id, waiting.call, false)) {} }, enabled = enabled, hint = "Refuse this step", says = "Don’t allow, $who")
                    }
                }
                is AgentAsk.Question -> Questions(waiting, enabled, who) { answers -> ask(AgentRequest.Reply(agent.id, waiting.call, answers)) {} }
            }
        }
        if (writing) {
            HorizontalDivider(thickness = 0.5.dp, color = p.hairline)
            WordsBox(draft, { draft = it; store.agents.message(agent.id, it) }, "Message to ${agent.title}")
            Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                SButton(
                    "Send",
                    {
                        val text = draft.trim()
                        // The agent as it was when Send was pressed: the answer can come after it has moved on.
                        ask(AgentRequest.Send(agent.id, text)) { reply -> store.agents.sent(agent, text, reply); draft = ""; writing = false }
                    },
                    variant = ButtonVariant.Primary, enabled = enabled && draft.isNotBlank(), says = "Send to $who",
                )
                SButton("Cancel", { writing = false; store.agents.message(agent.id, null) }, variant = ButtonVariant.Ghost, says = "Cancel the message to $who")
            }
        }
        agent.blocked?.takeIf { agent.toBringIn != null }?.let { BlockedWork(it) }
        if (copy.saveAtComputer) SText(SAVE_AT_COMPUTER, style = Type.caption, tone = TextTone.Secondary)
        if (copy.removeAtComputer) SText(REMOVE_COPY_AT_COMPUTER, style = Type.caption, tone = TextTone.Muted)
        if (copy.bringIn || copy.fit != null || copy.save) FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (copy.bringIn) SButton(
                BRING_IN, { bringing = true }, variant = ButtonVariant.Primary, enabled = enabled,
                hint = "Review before adding its work to the project", says = "$BRING_IN, $who",
            )
            copy.fit?.let { label -> SButton(label, { ask(AgentRequest.FitToProject(agent.id)) {} }, enabled = enabled, hint = "Sends it Sovra's request; it works on it like any other") }
            if (copy.save) SButton(SAVE_CHANGES_ASK, { saving = true }, enabled = enabled, hint = "Shows what would be saved and asks first", says = "$SAVE_CHANGES_ASK, $who")
        }
        // How the last try went, said when it changes, as a sent message is.
        copyNoteShown(agent)?.let { note ->
            Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                SIcon(if (note.ok) SovraIcons.Check else SovraIcons.Alert, null, tint = if (note.ok) p.success else p.warning, size = 16.dp)
                SText(note.text, Modifier.weight(1f), style = Type.caption, tone = if (note.ok) TextTone.Success else TextTone.Warning)
            }
        }
        // The card looks the same after a message went, so it says so itself.
        sent?.let { note ->
            Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                SIcon(SovraIcons.Check, null, tint = p.success, size = 16.dp)
                SText(note, Modifier.weight(1f), style = Type.caption, tone = TextTone.Secondary)
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = p.hairline)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            // Open shows the agent in Sovra's window. While that is closed the button stays in its
            // place and says why it waits; everything else here does not need the window.
            SButton(
                "Open", { ask(AgentRequest.Open(agent.id)) { onOpened() } }, enabled = enabled && !windowClosed,
                hint = "Open ${agent.title} on your computer and here", whyNot = if (windowClosed) OPEN_NEEDS_WINDOW else null,
            )
            if (!writing) SButton("Message", { writing = true; store.agents.message(agent.id, draft) }, enabled = enabled, hint = "Write to ${agent.title}")
            if (agent.state == AgentState.Working || agent.state == AgentState.NeedsYou) {
                SButton("Stop", { stopping = true }, variant = ButtonVariant.Danger, enabled = enabled, hint = "Stop ${agent.title}", says = "Stop $who")
            }
            if (agent.state == AgentState.Finished || agent.state == AgentState.Stuck) {
                SButton(GOT_IT, { ask(AgentRequest.Seen(agent.id)) {} }, variant = ButtonVariant.Ghost, enabled = enabled, hint = "Move ${agent.title} to Earlier", says = "$GOT_IT, $who")
            }
        }
    }
}

/** Why an agent's work was not brought in, and the files in the way, which open on a tap. */
@Composable
private fun BlockedWork(blocked: Blocked) {
    val p = LocalPalette.current
    var open by rememberSaveable(blocked.words) { mutableStateOf(false) }
    val said = remember(blocked) { blockedSpoken(blocked) }
    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        SText(blocked.words, Modifier.semantics { contentDescription = said }, style = Type.caption, tone = TextTone.Warning)
        if (blocked.files.isNotEmpty()) {
            val heading = filesHeading(blocked.files.size)
            SButton(
                heading, { open = !open }, Modifier.semantics { stateDescription = if (open) "Shown" else "Hidden" },
                variant = ButtonVariant.Ghost, compact = true, hint = if (open) "Hides the files" else "Shows every file",
            )
            // Full paths, wrapped, never cut.
            if (open) Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.control))
                    .background(p.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = Space.small),
                verticalArrangement = Arrangement.spacedBy(Space.compact),
            ) {
                blocked.files.forEach { SText(it, style = Type.caption.copy(fontFamily = FontFamily.Monospace)) }
            }
        }
    }
}

/** How tall long words start, before Show more opens them. Grows with the text size. */
private val SHUT_HEIGHT = 150.dp

/**
 * What an agent wrote, as Markdown. Long words start in a box of a few lines that scrolls,
 * with Show more to open all of it. A screen reader hears the words without the marks.
 *
 * @param about what the words are, said before them.
 */
@Composable
private fun MarkdownBox(text: String, about: String) {
    var open by rememberSaveable(text) { mutableStateOf(false) }
    val long = remember(text) { needsShowMore(text) }
    val said = remember(text) { spokenMarkdown(text) }
    val shut = SHUT_HEIGHT * LocalDensity.current.fontScale
    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (long && !open) Modifier.heightIn(max = shut).verticalScroll(rememberScrollState()) else Modifier),
        ) {
            Box(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$about: $said" }) { Markdown(text) }
        }
        if (long) {
            val label = if (open) "Show less" else "Show more"
            SButton(label, { open = !open }, variant = ButtonVariant.Ghost, compact = true, says = "$label, $about")
        }
    }
}

/**
 * The answers to send, one list per question, or null while one is missing. Typed words win
 * over a choice for a question with one answer and join the choices for one with several.
 */
fun questionAnswers(questions: List<AskQuestion>, chosen: List<Set<String>>, typed: List<String>): List<List<String>>? =
    questions.mapIndexed { index, question ->
        val words = typed[index].trim()
        val picks = question.options.map { it.label }.filter { it in chosen[index] }
        when {
            words.isEmpty() -> picks
            question.multiple -> picks + words
            else -> listOf(words)
        }.ifEmpty { return null }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Questions(ask: AgentAsk.Question, enabled: Boolean, who: String, onAnswer: (List<List<String>>) -> Unit) {
    val p = LocalPalette.current
    // Saved, not only remembered: a half-written answer survives scrolling the card
    // away to read another agent, and a change of theme or text size.
    val chosen = rememberSaveable(ask.call, saver = listSaver<SnapshotStateList<Set<String>>, ArrayList<String>>(
        save = { list -> list.map { ArrayList(it) } },
        restore = { saved -> saved.map { it.toSet() }.toMutableStateList() },
    )) { mutableStateListOf(*Array(ask.questions.size) { emptySet<String>() }) }
    val typed = rememberSaveable(ask.call, saver = listSaver<SnapshotStateList<String>, String>(
        save = { it.toList() },
        restore = { it.toMutableStateList() },
    )) { mutableStateListOf(*Array(ask.questions.size) { "" }) }
    // One question with one answer: the button is the answer. Anything more is sent together.
    val oneTap = ask.questions.size == 1 && !ask.questions[0].multiple
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        ask.questions.forEachIndexed { index, question ->
            SText(question.question, style = Type.label)
            if (question.multiple) SText("Choose as many as you like.", style = Type.caption, tone = TextTone.Secondary)
            if (question.options.isNotEmpty()) {
                val groupShape = RoundedCornerShape(Radius.control)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(groupShape)
                        .background(p.surfaceContainerHigh),
                ) {
                    question.options.forEachIndexed { optionIndex, option ->
                        val on = option.label in chosen[index]
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = Layout.control)
                                .background(if (on) p.selection else p.surfaceContainerHigh)
                                .clickable(enabled = enabled, role = if (question.multiple) Role.Checkbox else Role.Button, onClickLabel = "Answer ${option.label}") {
                                    if (oneTap) onAnswer(listOf(listOf(option.label)))
                                    else chosen[index] = when {
                                        on -> chosen[index] - option.label
                                        question.multiple -> chosen[index] + option.label
                                        else -> setOf(option.label)
                                    }
                                }
                                .semantics { if (!oneTap) selected = on }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Space.small),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    SText(option.label, style = Type.label, tone = if (on) TextTone.Link else TextTone.Primary)
                                    if (option.description.isNotBlank()) SText(option.description, style = Type.caption, tone = TextTone.Secondary)
                                }
                                if (on) SIcon(SovraIcons.Check, null, tint = p.link, size = 16.dp)
                            }
                        }
                        if (optionIndex < question.options.lastIndex) {
                            HorizontalDivider(
                                Modifier.padding(start = 12.dp),
                                thickness = 0.5.dp,
                                color = p.hairline,
                            )
                        }
                    }
                }
            }
            WordsBox(typed[index], { typed[index] = it }, if (question.options.isEmpty()) "Your answer" else "Or write your own answer", question.question)
        }
        val answers = questionAnswers(ask.questions, chosen, typed)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            SButton("Send answer", { answers?.let(onAnswer) }, variant = ButtonVariant.Primary, enabled = enabled && answers != null, says = "Send answer to $who")
            SButton("Skip", { onAnswer(emptyList()) }, variant = ButtonVariant.Ghost, enabled = enabled, hint = "Let the helper decide", says = "Skip the question from $who")
        }
    }
}

/** A text box that grows with what is written. */
@Composable
internal fun WordsBox(value: String, onChange: (String) -> Unit, placeholder: String, label: String = placeholder, minHeight: androidx.compose.ui.unit.Dp = Layout.control) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.control)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .background(p.surfaceContainerHigh)
            .border(0.5.dp, p.hairline, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (value.isEmpty()) SText(placeholder, tone = TextTone.Muted, maxLines = 2)
        BasicTextField(
            value, onChange,
            Modifier.fillMaxWidth().heightIn(min = minHeight - 20.dp, max = 200.dp).semantics { contentDescription = label },
            textStyle = Type.body.copy(color = p.text),
            cursorBrush = SolidColor(p.ring),
        )
    }
}

/** Where a new agent goes until the person picks: the project just opened, or the first one listed. */
internal fun suggestedProject(board: AgentBoard, opened: String?): String? =
    if (opened == null) board.projects.firstOrNull()?.folder else board.projects.firstOrNull { it.folder == opened }?.folder

@Composable
private fun NewAgent(
    store: RemoteStore, state: AgentsState, board: AgentBoard, form: NewAgentForm, opened: String?, live: Boolean, browsing: Boolean, onBrowse: (Boolean) -> Unit,
    onStarted: (String) -> Unit,
) {
    val p = LocalPalette.current
    // Every choice is kept with the agents, so closing this form, leaving the page or a start
    // that fails loses none of them. The box itself holds what is typed: a field fed from
    // elsewhere can drop letters.
    val edit = store.agents::edit
    // Read from the agents themselves: on Try again this form opens before the page has heard of the change.
    var text by remember { mutableStateOf(store.agents.drafts.value.form.text) }
    // Wait for a newly opened project. Never send a draft to a different folder by default.
    val project = form.project ?: suggestedProject(board, opened)
    // A folder chosen by hand. It stays on offer when a project is picked instead.
    val picked = form.picked?.let { ChosenFolder(it, form.newFolder) }
    val helper = chosenHelper(board, form.helper)
    var sending by remember { mutableStateOf(false) }
    // What was written above stays while a folder is chosen.
    if (browsing) return FolderPicker(store, live, madeLater = true, onClose = { onBrowse(false) }) { folder ->
        val known = folder.newFolder == null && board.projects.any { it.folder == folder.folder.path }
        edit {
            // A busy project suggests a copy again, so two agents don't meet in the same files.
            if (known) it.copy(project = folder.folder.path, ownCopy = null)
            else it.copy(project = PICKED, picked = folder.folder, newFolder = folder.newFolder, ownCopy = null)
        }
        onBrowse(false)
        null
    }
    val chosen = board.projects.firstOrNull { it.folder == project }
    val place = picked.takeIf { project == PICKED }
    // Offered unless the computer says this project cannot be copied yet. An older computer
    // does not say; it answers that when it starts.
    val canCopy = place?.canCopy ?: offersOwnCopy(chosen)
    val copy = canCopy && (form.ownCopy ?: (chosen?.busy == true))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
            SText("What should it do?", style = Type.label)
            WordsBox(text, { words -> text = words; edit { it.copy(text = words, project = project) } }, "For example: add a search box to the shop page", "What should the helper do?", minHeight = 96.dp)
        }
        Choice(
            "Project",
            board.projects.map { it.folder to (board.projectLabel(it) + if (it.busy) " · a session is running here" else "") } + listOfNotNull(picked?.let { PICKED to it.label }),
            project,
            last = { SButton("Choose a folder…", { onBrowse(true) }, enabled = live, hint = "Look through the folders on your computer") },
        ) { chosen -> edit { it.copy(project = chosen, ownCopy = null) } }
        // Kept by the helper's id, never its name: two helpers can share a name.
        if (board.helpers.size > 1) Choice("Helper", board.helpers.map { it.key to it.name }, helper?.key) { chosen -> edit { it.copy(helper = chosen) } }
        // Nothing to choose, but with others listed below it says who does the work.
        else if (helper != null && board.helpersToSetUp.isNotEmpty()) Row(
            Modifier.fillMaxWidth().heightIn(min = Layout.control).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            SText("Helper", Modifier.weight(1f), style = Type.label)
            SText(helper.name, tone = TextTone.Secondary, maxLines = 2)
        }
        // Shown so the person knows they exist, below the ones that can be picked. Never a choice.
        if (board.helpersToSetUp.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
            SText(NOT_READY_YET, Modifier.semantics { heading() }, style = Type.label)
            board.helpersToSetUp.forEach { waiting ->
                Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                    SText("${waiting.name} · ${waiting.label}", style = Type.label, tone = TextTone.Secondary)
                    SText(SET_UP_FIRST, style = Type.caption, tone = TextTone.Secondary)
                }
            }
        }
        // Said in place of the switch, so its absence is not a puzzle.
        if (place == null && chosen?.canCopy == false) SText(noCopyNote(chosen.name, chosen.busy), style = Type.caption, tone = TextTone.Secondary)
        if (canCopy) Row(
            Modifier.fillMaxWidth().heightIn(min = Layout.control),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            Column(Modifier.weight(1f)) {
                SText(OWN_COPY, style = Type.label)
                SText("Its changes stay apart from your project and from other sessions until you bring them in.", style = Type.caption, tone = TextTone.Secondary)
            }
            Switch(copy, { on -> edit { it.copy(ownCopy = on) } }, Modifier.semantics { contentDescription = OWN_COPY }, colors = SwitchDefaults.colors(checkedTrackColor = p.primary, uncheckedTrackColor = p.surfaceContainerHighest))
        }
        SText("It asks you before it changes anything.", style = Type.caption, tone = TextTone.Secondary)
        form.refused?.let { why ->
            Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(Space.snug)) {
                NoticeBanner(Tone.Warning, "The session did not start. $why")
                SText("What you wrote and chose is still here. Change it or tap Start to try again.", style = Type.caption, tone = TextTone.Secondary)
            }
        }
        // A grey button with no reason is a dead end: say what is missing.
        val blocker = if (sending) null else startBlocker(live, board.projects.size, chosen != null || place != null, text)
        blocker?.let { SText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.caption, tone = TextTone.Warning) }
        SButton(
            if (sending) "Starting…" else "Start",
            {
                val folder = place?.folder?.path ?: chosen?.folder
                if (folder != null) {
                    sending = true
                    edit { it.copy(refused = null) }
                    // Taken before asking: the reply can arrive after the new agent is already listed.
                    // Every choice as it was sent, so Try again runs the same thing in the same place.
                    val sent = form.copy(text = text.trim(), project = project, helper = helper?.key, ownCopy = copy, refused = null)
                    val accepted = PendingStart(sent, board.agents.map { it.id }, startMark(state.inbox), System.currentTimeMillis())
                    store.launch {
                        val result = try {
                            store.ask(AgentRequest.Start(folder, text.trim(), helper?.id, copy, place?.newFolder))
                        } finally {
                            sending = false
                        }
                        when (result) {
                            is Outcome.Ok -> { store.agents.started(accepted); onStarted(place?.path ?: folder) }
                            is Outcome.Failed -> edit { it.copy(refused = result.message) }
                        }
                    }
                }
            },
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            variant = ButtonVariant.Primary, enabled = !sending && blocker == null,
            hint = blocker?.let { "Not available yet. $it" },
        )
        VSpace(Space.large)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(title: String, options: List<Pair<String, String>>, chosen: String?, last: @Composable () -> Unit = {}, onChoose: (String) -> Unit) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SText(title, style = Type.label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            options.forEach { (id, label) ->
                val on = id == chosen
                val shape = RoundedCornerShape(Radius.control)
                Row(
                    Modifier
                        .heightIn(min = Layout.control)
                        .clip(shape)
                        .background(if (on) p.selection else p.surfaceContainerLow)
                        .border(0.5.dp, if (on) p.ring.copy(alpha = 0.55f) else p.hairline, shape)
                        .clickable(role = Role.RadioButton, onClickLabel = "Choose $label") { onChoose(id) }
                        .semantics { selected = on }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug),
                ) {
                    if (on) SIcon(SovraIcons.Check, null, tint = p.link, size = 16.dp)
                    SText(label, style = Type.label, tone = if (on) TextTone.Link else TextTone.Primary)
                }
            }
            last()
        }
    }
}

private const val PICKED = NewAgentForm.PICKED

/** The shortcut to sessions, with how many wait for the person. */
@Composable
fun AgentsButton(needsYou: Long, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.control)
    Row(
        Modifier
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(p.surfaceContainerLow)
            .border(0.5.dp, p.hairline, shape)
            .clickable(role = Role.Button, onClickLabel = "See every session", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = if (needsYou > 0) "Sessions, ${needing(needsYou)}" else "Sessions" }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        SIcon(SovraIcons.Sessions, null, tint = p.link, size = 20.dp)
        SText("Sessions", style = Type.label, maxLines = 1)
        if (needsYou > 0) CountBadge(needsYou)
    }
}
