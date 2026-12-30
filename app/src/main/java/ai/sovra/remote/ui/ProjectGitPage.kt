package ai.sovra.remote.ui

import ai.sovra.remote.data.GitState
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentCard
import ai.sovra.remote.protocol.GIT_CHECKLIST_BYTES
import ai.sovra.remote.protocol.GitAction
import ai.sovra.remote.protocol.GitOperation
import ai.sovra.remote.protocol.GitPhase
import ai.sovra.remote.protocol.GitReport
import ai.sovra.remote.protocol.ProjectGitFilter
import ai.sovra.remote.protocol.canCheckGit
import ai.sovra.remote.protocol.filterBranches
import ai.sovra.remote.protocol.gitHelpers
import ai.sovra.remote.protocol.prepareGit
import ai.sovra.remote.protocol.providerLabel
import ai.sovra.remote.protocol.utf8Length
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun ProjectGitPage(
    store: RemoteStore, board: AgentBoard, project: String, live: Boolean, away: String?,
    /** As a part of Code: its name, its way back and the room round it are the ones of every part there. */
    place: PartPlace? = null,
    /** There: the way to another project's Git. */
    projects: @Composable () -> Unit = {},
    close: () -> Unit,
) {
    val git = store.agents.git
    val state by git.state.collectAsState()
    val operation = state.operation?.takeIf { it.project == project }
    // As a part of Code it has the branches that were read before in view while they are read again.
    val again = state.before?.takeIf { place != null && state.waiting && operation?.action == GitAction.List && it.project == project }
    val report = again ?: state.report?.takeIf { operation != null }
    val preview = report != null && state.mergeUnderReview(project) != null
    val enabled = live && !state.waiting
    var query by rememberSaveable(project) { mutableStateOf("") }
    var filterName by rememberSaveable(project) { mutableStateOf(ProjectGitFilter.ALL.name) }
    val filter = ProjectGitFilter.entries.firstOrNull { it.name == filterName } ?: ProjectGitFilter.ALL

    suspend fun readNow(source: String = "") {
        val request = GitOperation(project, if (source.isEmpty()) GitAction.List else GitAction.Preview, source)
        git.run(request, ask = store::ask)
    }

    fun read(source: String = "") {
        store.launch { readNow(source) }
    }

    // Never overwrite an in-flight result on rotation or after stepping out to see an agent.
    var opened by remember(project) { mutableStateOf(false) }
    LaunchedEffect(project, live, operation == null, state.waiting) {
        if (!enabled) return@LaunchedEffect
        // Branches change while the part is closed. A review or a pull keeps its result.
        if (operation == null || (place != null && !opened && operation.action == GitAction.List)) read()
        opened = true
    }
    val back = place?.onBack ?: { if (preview && enabled) read() else close() }
    if (place == null) BackHandler(onBack = back)
    val p = LocalPalette.current

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (place == null) PageHeading(
            back = { IconAction(SovraIcons.Back, if (preview && enabled) "Back to branches" else "Back to sessions", back) },
            buttons = {
                IconAction(
                    SovraIcons.Refresh,
                    "Refresh Git",
                    { read(if (preview) report.source else "") },
                    enabled = enabled,
                )
            },
        ) {
            Column {
                SText(if (preview) "Review merge" else "Git", Modifier.semantics { heading() }, style = Type.sectionTitle, maxLines = 1)
                SText(project, style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
            }
        }
        away?.let { NoticeBanner(Tone.Warning, it) }
        key(operation?.request) {
            PullToUpdate(
                // Its end is waited for also when this page closes meanwhile.
                onUpdate = { if (enabled) store.launch { readNow(if (preview) report.source else "") }.join() },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = place?.topRoom ?: 0.dp, bottom = (place?.bottomRoom ?: 0.dp) + Space.large),
                    verticalArrangement = Arrangement.spacedBy(Space.medium),
                ) {
                    if (place != null) item("heading") {
                        Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                            PartTitle(place)
                            if (!preview) projects()
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                                SText(project, Modifier.weight(1f).padding(start = Space.small), style = Type.caption, tone = TextTone.Secondary)
                                IconAction(SovraIcons.Refresh, "Refresh Git", { read(if (preview) report.source else "") }, enabled = enabled)
                            }
                        }
                    }
                    if (again != null) item("again") {
                        LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = "Reading branches again" }, color = p.primary, trackColor = p.surfaceContainerHigh)
                    }
                    if (operation == null) {
                        item("loading") {
                            GroupedSection {
                                Column(
                                    Modifier.fillMaxWidth().padding(Space.medium),
                                    verticalArrangement = Arrangement.spacedBy(Space.small),
                                ) {
                                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.primary, trackColor = p.surfaceContainerHigh)
                                    SText(
                                        if (state.waiting) "Waiting for the other project to finish…" else "Reading branches…",
                                        style = Type.body,
                                        tone = TextTone.Secondary,
                                    )
                                }
                            }
                        }
                    } else if (state.problem != null) {
                        item("problem") {
                            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                                NoticeBanner(Tone.Warning, state.problem.orEmpty())
                                SButton("Check branches", { read() }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary, enabled = enabled)
                            }
                        }
                    } else if (state.checkingWith != null) {
                        val helper = board.gitHelpers(project, operation.source).firstOrNull { it.id == state.checkingWith }
                        item("checking") {
                            GroupedSection(header = "Merge checklist") {
                                Column(
                                    Modifier.fillMaxWidth().padding(Space.medium),
                                    verticalArrangement = Arrangement.spacedBy(Space.small),
                                ) {
                                    SText(if (state.waiting) "Sending checklist…" else "Checklist sent", style = Type.label)
                                    SText("Read the reply in Sessions. Review the branch again when the checks are complete.", tone = TextTone.Secondary)
                                    helper?.let {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(Space.small),
                                        ) {
                                            SText("${numbered(it)} · ${it.label}", Modifier.weight(1f), style = Type.caption, tone = TextTone.Secondary)
                                            GitPill(providerLabel(it.helper))
                                        }
                                    }
                                    SButton("Review again", { read(operation.source) }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary, enabled = enabled && helper?.canCheckGit() != false)
                                    SButton(if (place == null) "Back to sessions" else BACK_TO_TALK, close, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost)
                                }
                            }
                        }
                    } else if (report == null || report.phase != GitPhase.Ready) {
                        item("status") {
                            GroupedSection {
                                Column(
                                    Modifier.fillMaxWidth().padding(Space.medium),
                                    verticalArrangement = Arrangement.spacedBy(Space.small),
                                ) {
                                    if (state.waiting) {
                                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.primary, trackColor = p.surfaceContainerHigh)
                                    }
                                    report?.steps?.forEach { SText(it, style = Type.caption, tone = TextTone.Secondary) }
                                    val tone = when (report?.phase) {
                                        GitPhase.Blocked -> TextTone.Warning
                                        GitPhase.Done -> TextTone.Success
                                        else -> TextTone.Primary
                                    }
                                    SText(
                                        report?.message ?: "Checking with your computer…",
                                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                        tone = tone,
                                    )
                                    if (!state.waiting) {
                                        if (report?.phase == GitPhase.Blocked && operation.source.isNotEmpty()) {
                                            SButton("Review again", { read(operation.source) }, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary, enabled = enabled)
                                        }
                                        SButton("See branches", { read() }, Modifier.fillMaxWidth(), variant = ButtonVariant.Secondary, enabled = enabled)
                                    }
                                }
                            }
                        }
                    } else if (preview) {
                        item("preview") {
                            MergeReview(store, board, report, enabled && report == board.git) { read(report.source) }
                        }
                    } else {
                        val allBranches = report.branches.filter { it.name != report.target }
                        val filteredBranches = board.filterBranches(project, allBranches, filter, query)
                        val currentTip = report.branches.firstOrNull { it.name == report.target }

                        item("current") {
                            GroupedSection(header = "Current branch") {
                                GroupedRow(
                                    title = report.target.ifEmpty { "No branch checked out" },
                                    subtitle = currentTip?.let { "${it.tip.take(8)} · ${it.subject}" },
                                    icon = SovraIcons.Code,
                                    titleMaxLines = 3,
                                    subtitleMaxLines = 3,
                                )
                                Column(
                                    Modifier.fillMaxWidth().padding(Space.medium),
                                    verticalArrangement = Arrangement.spacedBy(Space.small),
                                ) {
                                    if (report.upstream.isNotEmpty()) {
                                        SText("Tracks ${report.upstream}", style = Type.caption, tone = TextTone.Secondary)
                                        if (again == null && report != board.git) {
                                            SText("Refresh Git before pulling updates.", style = Type.caption, tone = TextTone.Warning)
                                        }
                                        WriteButton(store, report, enabled && report == board.git)
                                    } else {
                                        SText("There’s no remote branch to pull from.", style = Type.caption, tone = TextTone.Secondary)
                                    }
                                }
                            }
                        }

                        item("filters") {
                            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                                SText(
                                    "Branches and worktrees",
                                    Modifier.padding(horizontal = Space.small).semantics { heading() },
                                    style = Type.label,
                                    tone = TextTone.Secondary,
                                )
                                if (allBranches.isNotEmpty()) {
                                    SearchBox(
                                        value = query,
                                        onChange = { query = it },
                                        placeholder = "Search branches, worktrees, or helpers…",
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Row(
                                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                                    ) {
                                        ProjectGitFilter.entries.forEach { option ->
                                            val count = remember(allBranches, option) {
                                                filterBranches(allBranches, option).size
                                            }
                                            val label = if (count == 0) option.label else "${option.label} · $count"
                                            GitFilterPill(
                                                label = label,
                                                active = filter == option,
                                                onClick = { filterName = option.name },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (allBranches.isEmpty()) {
                            item("empty-branches") {
                                GroupedSection {
                                    Column(
                                        Modifier.fillMaxWidth().padding(Space.medium),
                                        verticalArrangement = Arrangement.spacedBy(Space.compact),
                                    ) {
                                        SText("No other local branches yet.", style = Type.body, tone = TextTone.Secondary)
                                    }
                                }
                            }
                        } else if (filteredBranches.isEmpty()) {
                            item("empty-filtered") {
                                GroupedSection {
                                    Column(
                                        Modifier.fillMaxWidth().padding(Space.medium),
                                        verticalArrangement = Arrangement.spacedBy(Space.small),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        SIcon(SovraIcons.Search, null, tint = p.mutedText, size = 28.dp)
                                        SText(
                                            emptyBranchesNote(filter, query),
                                            style = Type.body,
                                            tone = TextTone.Secondary,
                                        )
                                        SButton(
                                            "Clear filters",
                                            { filterName = ProjectGitFilter.ALL.name; query = "" },
                                            variant = ButtonVariant.Secondary,
                                            compact = true,
                                        )
                                    }
                                }
                            }
                        } else {
                            item("branch-list") {
                                GroupedSection(
                                    footer = "Review a branch to bring its saved commits into ${report.target}.",
                                ) {
                                    filteredBranches.forEach { branch ->
                                        val helpers = board.gitHelpers(project, branch.name)
                                        Column(Modifier.fillMaxWidth()) {
                                            Column(
                                                Modifier.fillMaxWidth().padding(Space.medium),
                                                verticalArrangement = Arrangement.spacedBy(Space.small),
                                            ) {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                                                ) {
                                                    SText(branch.name, Modifier.weight(1f), style = Type.label, maxLines = 2)
                                                    if (branch.folder.isNotBlank()) {
                                                        GitPill("Worktree", accent = true)
                                                    }
                                                }
                                                if (branch.folder.isNotBlank()) {
                                                    SText(branch.folder, style = Type.caption.copy(fontFamily = FontFamily.Monospace), tone = TextTone.Secondary)
                                                }
                                                SText("${branch.tip.take(8)} · ${branch.subject}", style = Type.caption, tone = TextTone.Secondary)
                                                if (helpers.isNotEmpty()) {
                                                    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                                                        helpers.forEach { helper ->
                                                            Row(
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(Space.small),
                                                            ) {
                                                                SText("${numbered(helper)} · ${helper.label}", Modifier.weight(1f), style = Type.caption, tone = TextTone.Secondary)
                                                                GitPill(providerLabel(helper.helper))
                                                            }
                                                        }
                                                    }
                                                }
                                                SButton(
                                                    "Review changes",
                                                    { read(branch.name) },
                                                    Modifier.fillMaxWidth(),
                                                    variant = ButtonVariant.Secondary,
                                                    enabled = enabled,
                                                    says = "Review changes in ${branch.name}",
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The merge of [project] that is read before it is done, and that Back leaves first. */
internal fun GitState.mergeUnderReview(project: String): GitReport? =
    report?.takeIf { operation?.project == project && it.phase == GitPhase.Ready && it.source.isNotEmpty() }

private fun emptyBranchesNote(filter: ProjectGitFilter, query: String): String {
    val parts = buildList {
        if (filter != ProjectGitFilter.ALL) add(filter.label.lowercase())
        query.trim().takeIf(String::isNotEmpty)?.let { add("“$it”") }
    }
    return if (parts.isEmpty()) "No matching branches." else "No branches match ${parts.joinToString(" · ")}."
}

@Composable
private fun GitPill(label: String, accent: Boolean = false) {
    val p = LocalPalette.current
    Box(
        Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(if (accent) p.selection else p.surfaceContainerHigh)
            .padding(horizontal = Space.small, vertical = 3.dp),
    ) {
        SText(
            label,
            style = Type.caption.copy(fontWeight = FontWeight.Medium),
            tone = if (accent) TextTone.Link else TextTone.Secondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun GitFilterPill(label: String, active: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.pill)
    Box(
        Modifier
            .heightIn(min = Layout.control)
            .clip(shape)
            .background(if (active) p.selection else p.surfaceContainerLow)
            .then(if (active) Modifier.border(0.5.dp, p.ring.copy(alpha = 0.55f), shape) else Modifier)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MergeReview(store: RemoteStore, board: AgentBoard, report: GitReport, enabled: Boolean, refresh: () -> Unit) {
    val p = LocalPalette.current
    val drafts by store.agents.drafts.collectAsState()
    val checklist = drafts.checklists[report.project to report.source].orEmpty()
    val helpers = board.gitHelpers(report.project, report.source)
    val busy = helpers.any { !it.canCheckGit() }
    var expanded by rememberSaveable(report.project, report.source, report.tip) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        GroupedSection(header = "Merge summary") {
            Column(
                Modifier.fillMaxWidth().padding(Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SText("${report.source} → ${report.target}", style = Type.sectionTitle)
                SText(
                    "${report.tip.take(8)} → ${report.head.take(8)}",
                    style = Type.caption.copy(fontFamily = FontFamily.Monospace),
                    tone = TextTone.Secondary,
                )
                SText(report.message)
                SText("Only committed changes are included. Nothing is pushed.", style = Type.caption, tone = TextTone.Secondary)
            }
            if (report.files.isNotEmpty()) {
                val count = if (report.files.size == 1) "1 file" else "${report.files.size} files"
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small),
                    verticalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    SButton(
                        if (expanded) "Hide files" else "Review $count",
                        { expanded = !expanded },
                        Modifier.fillMaxWidth(),
                        variant = ButtonVariant.Ghost,
                    )
                    if (expanded) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.control))
                                .background(p.surfaceContainerHigh)
                                .padding(horizontal = 12.dp, vertical = Space.small),
                            verticalArrangement = Arrangement.spacedBy(Space.compact),
                        ) {
                            report.files.forEach { file ->
                                SText(file, style = Type.caption.copy(fontFamily = FontFamily.Monospace))
                            }
                        }
                    }
                }
            }
        }

        GroupedSection(header = "Merge checklist · optional") {
            Column(
                Modifier.fillMaxWidth().padding(Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                WordsBox(
                    checklist,
                    { store.agents.checklist(report.project, report.source, it) },
                    "For example, check the tests pass",
                    "Merge checklist",
                )
                val overLimit = utf8Length(checklist) > GIT_CHECKLIST_BYTES
                if (overLimit) {
                    SText("Shorten the checklist to 2,000 bytes. Your draft is still here.", style = Type.caption, tone = TextTone.Warning)
                } else if (checklist.isNotBlank()) {
                    SText(
                        "Check these items yourself or ask a helper in an idle session on this branch. Git won’t run them.",
                        style = Type.caption,
                        tone = TextTone.Secondary,
                    )
                    val idleHelpers = helpers.filter(AgentCard::canCheckGit)
                    if (idleHelpers.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Space.small),
                            verticalArrangement = Arrangement.spacedBy(Space.small),
                        ) {
                            idleHelpers.forEach { agent ->
                                SButton(
                                    "Ask ${numbered(agent)} to check",
                                    {
                                        agent.prepareGit(checklist)?.let { message ->
                                            store.launch { store.agents.git.check(report, message, store::ask) }
                                        }
                                    },
                                    enabled = enabled,
                                    hint = "Send checklist to ${numbered(agent)} (${providerLabel(agent.helper)})",
                                )
                            }
                        }
                    }
                }
                if (!enabled || busy) {
                    SText(
                        if (busy) "Wait for the session to finish before merging." else "Refresh the review before merging.",
                        style = Type.caption,
                        tone = TextTone.Warning,
                    )
                    if (!busy) SButton("Refresh review", refresh, Modifier.fillMaxWidth(), variant = ButtonVariant.Secondary)
                }
                WriteButton(store, report, enabled && !busy && !overLimit, checklist)
            }
        }
    }
}

@Composable
private fun WriteButton(store: RemoteStore, report: GitReport, enabled: Boolean, checklist: String = "") {
    val pull = report.source.isEmpty()
    var confirming by remember(report, checklist, enabled) { mutableStateOf(false) }
    var followed by remember(confirming) { mutableStateOf(false) }
    val valid = remember(report, checklist) { report.confirmed(checklist, followed = true) != null }
    SButton(
        if (pull) "Pull updates" else "Merge changes",
        { confirming = true },
        Modifier.fillMaxWidth(),
        variant = if (pull) ButtonVariant.Secondary else ButtonVariant.Primary,
        enabled = enabled && valid,
    )
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        containerColor = LocalPalette.current.surface,
        title = { SText(if (pull) "Pull updates?" else "Merge changes?", style = Type.sectionTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                SText(report.project, style = Type.caption, tone = TextTone.Secondary)
                if (pull) SText("Download from ${report.upstream} and update ${report.target} only if it can move forward without a merge.")
                else SText("Merge ${report.source} (${report.tip.take(8)}) into ${report.target} (${report.head.take(8)}) on your computer.")
                SText("Nothing will be pushed.", tone = TextTone.Secondary)
                if (checklist.isNotBlank()) {
                    SText(checklist)
                    val p = LocalPalette.current
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = Layout.control).toggleable(followed, role = Role.Checkbox) { followed = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            followed,
                            null,
                            colors = CheckboxDefaults.colors(
                                checkedColor = p.primary,
                                uncheckedColor = p.secondaryText,
                                checkmarkColor = p.primaryForeground,
                            ),
                        )
                        SText("I’ve followed the checklist", Modifier.padding(start = Space.small))
                    }
                }
            }
        },
        confirmButton = {
            SButton(
                if (pull) "Pull now" else "Merge now",
                {
                    report.confirmed(checklist, followed)?.let { request ->
                        confirming = false
                        store.launch { store.agents.git.run(request, report, store::ask) }
                    }
                },
                variant = ButtonVariant.Primary,
                enabled = enabled && (followed || checklist.isBlank()),
            )
        },
        dismissButton = { SButton("Cancel", { confirming = false }, variant = ButtonVariant.Ghost) },
    )
}
