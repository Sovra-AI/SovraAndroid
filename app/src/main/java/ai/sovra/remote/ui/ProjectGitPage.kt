package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentCard
import ai.sovra.remote.protocol.GIT_CHECKLIST_BYTES
import ai.sovra.remote.protocol.GitAction
import ai.sovra.remote.protocol.GitOperation
import ai.sovra.remote.protocol.GitPhase
import ai.sovra.remote.protocol.GitReport
import ai.sovra.remote.protocol.canCheckGit
import ai.sovra.remote.protocol.gitHelpers
import ai.sovra.remote.protocol.prepareGit
import ai.sovra.remote.protocol.utf8Length
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

@Composable
internal fun ProjectGitPage(store: RemoteStore, board: AgentBoard, project: String, live: Boolean, away: String?, close: () -> Unit) {
    val git = store.agents.git
    val state by git.state.collectAsState()
    val operation = state.operation?.takeIf { it.project == project }
    val report = state.report?.takeIf { operation != null }
    val preview = report?.phase == GitPhase.Ready && report.source.isNotEmpty()
    val enabled = live && !state.waiting
    fun read(source: String = "") {
        val request = GitOperation(project, if (source.isEmpty()) GitAction.List else GitAction.Preview, source)
        store.launch { git.run(request, ask = store::ask) }
    }
    // Never overwrite an in-flight result on rotation or after stepping out to see an agent.
    LaunchedEffect(project, live, operation == null, state.waiting) {
        if (enabled && operation == null) read()
    }
    val back = { if (preview && enabled) read() else close() }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconAction(SovraIcons.Back, if (preview && enabled) "Back to branches" else "Back to sessions", back)
            Column(Modifier.weight(1f)) {
                SText(if (preview) "Review merge" else "Git", Modifier.semantics { heading() }, style = Type.sectionTitle)
                SText(project, style = Type.caption, tone = TextTone.Secondary)
            }
            IconAction(SovraIcons.Refresh, "Refresh Git", { read(if (preview) report.source else "") }, enabled = enabled)
        }
        away?.let { NoticeBanner(Tone.Warning, it) }
        key(operation?.request) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                if (operation == null) {
                    item { SText(if (state.waiting) "Waiting for the other project to finish…" else "Reading branches…") }
                } else if (state.problem != null) {
                    item {
                        NoticeBanner(Tone.Warning, state.problem.orEmpty())
                        SButton("Check branches", { read() }, enabled = enabled)
                    }
                } else if (state.checkingWith != null) {
                    val helper = board.gitHelpers(project, operation.source).firstOrNull { it.id == state.checkingWith }
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            SText(if (state.waiting) "Sending checklist…" else "Checklist sent", style = Type.label)
                            SText("Read the reply in Sessions. Review the branch again when the checks are complete.")
                            helper?.let { SText("${numbered(it)} · ${it.label}", tone = TextTone.Secondary) }
                            SButton("Review again", { read(operation.source) }, enabled = enabled && helper?.canCheckGit() != false)
                            SButton("Back to sessions", close, variant = ButtonVariant.Ghost)
                        }
                    }
                } else if (report == null || report.phase != GitPhase.Ready) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            if (state.waiting) LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalPalette.current.primary)
                            report?.steps?.forEach { SText(it, style = Type.caption, tone = TextTone.Secondary) }
                            val tone = when (report?.phase) {
                                GitPhase.Blocked -> TextTone.Warning
                                GitPhase.Done -> TextTone.Success
                                else -> TextTone.Primary
                            }
                            SText(report?.message ?: "Checking with your computer…", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, tone = tone)
                            if (!state.waiting) {
                                if (report?.phase == GitPhase.Blocked && operation.source.isNotEmpty()) {
                                    SButton("Review again", { read(operation.source) }, enabled = enabled)
                                }
                                SButton("See branches", { read() }, enabled = enabled)
                            }
                        }
                    }
                } else if (preview) {
                    item { MergeReview(store, board, report, enabled && report == board.git) { read(report.source) } }
                } else {
                    val branches = report.branches.filter { it.name != report.target }
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            SText("Current branch", style = Type.caption, tone = TextTone.Secondary)
                            SText(report.target.ifEmpty { "No branch checked out" }, style = Type.sectionTitle)
                            report.branches.firstOrNull { it.name == report.target }?.let {
                                SText("${it.tip.take(8)} · ${it.subject}", tone = TextTone.Secondary)
                            }
                            if (report.upstream.isNotEmpty()) {
                                SText("Tracks ${report.upstream}", style = Type.caption)
                                if (report != board.git) SText("Refresh Git before pulling updates.", tone = TextTone.Warning)
                                WriteButton(store, report, enabled && report == board.git)
                            } else SText("There’s no remote branch to pull from.", style = Type.caption, tone = TextTone.Secondary)
                        }
                    }
                    item {
                        SText("Branches and worktrees", Modifier.semantics { heading() }, style = Type.label)
                        if (branches.isEmpty()) SText("No other local branches yet.", tone = TextTone.Secondary)
                        else SText("Review a branch to bring its saved commits into ${report.target}.", style = Type.caption, tone = TextTone.Secondary)
                    }
                    items(branches) { branch ->
                        Card(Modifier.fillMaxWidth()) {
                            SText(branch.name, style = Type.label)
                            if (branch.folder.isNotBlank()) SText("Worktree · ${branch.folder}", style = Type.caption, tone = TextTone.Link)
                            SText("${branch.tip.take(8)} · ${branch.subject}", tone = TextTone.Secondary)
                            board.gitHelpers(project, branch.name).forEach { SText("${numbered(it)} · ${it.label}", style = Type.caption) }
                            SButton("Review changes", { read(branch.name) }, enabled = enabled, says = "Review changes in ${branch.name}")
                        }
                    }
                }
                item { VSpace(Space.large) }
            }
        }
    }
}

@Composable
private fun MergeReview(store: RemoteStore, board: AgentBoard, report: GitReport, enabled: Boolean, refresh: () -> Unit) {
    val drafts by store.agents.drafts.collectAsState()
    val checklist = drafts.checklists[report.project to report.source].orEmpty()
    val helpers = board.gitHelpers(report.project, report.source)
    val busy = helpers.any { !it.canCheckGit() }
    var expanded by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        SText("${report.source} → ${report.target}", style = Type.sectionTitle)
        SText("${report.tip.take(8)} → ${report.head.take(8)}", style = Type.caption, tone = TextTone.Secondary)
        SText(report.message)
        SText("Only committed changes are included. Nothing is pushed.", tone = TextTone.Secondary)
        if (report.files.isNotEmpty()) {
            val count = if (report.files.size == 1) "1 file" else "${report.files.size} files"
            SButton(if (expanded) "Hide files" else "Review $count", { expanded = !expanded }, variant = ButtonVariant.Ghost)
            if (expanded) report.files.forEach { SText(it, style = Type.caption) }
        }
    }
    VSpace(Space.small)
    Card(Modifier.fillMaxWidth()) {
        SText("Merge checklist · optional", style = Type.label)
        WordsBox(checklist, { store.agents.checklist(report.project, report.source, it) }, "For example, check the tests pass", "Merge checklist")
        val overLimit = utf8Length(checklist) > GIT_CHECKLIST_BYTES
        if (overLimit) SText("Shorten the checklist to 2,000 bytes. Your draft is still here.", tone = TextTone.Warning)
        else if (checklist.isNotBlank()) {
            SText("Check these items yourself or ask a helper in an idle session on this branch. Git won’t run them.", style = Type.caption, tone = TextTone.Secondary)
            helpers.filter(AgentCard::canCheckGit).forEach { agent ->
                SButton("Ask ${numbered(agent)} to check", {
                    agent.prepareGit(checklist)?.let { message -> store.launch { store.agents.git.check(report, message, store::ask) } }
                }, enabled = enabled)
            }
        }
        if (!enabled || busy) {
            SText(if (busy) "Wait for the session to finish before merging." else "Refresh the review before merging.", tone = TextTone.Warning)
            if (!busy) SButton("Refresh review", refresh)
        }
        WriteButton(store, report, enabled && !busy && !overLimit, checklist)
    }
}

@Composable
private fun WriteButton(store: RemoteStore, report: GitReport, enabled: Boolean, checklist: String = "") {
    val pull = report.source.isEmpty()
    var confirming by remember(report, checklist, enabled) { mutableStateOf(false) }
    var followed by remember(confirming) { mutableStateOf(false) }
    val valid = remember(report, checklist) { report.confirmed(checklist, followed = true) != null }
    SButton(if (pull) "Pull updates" else "Merge changes", { confirming = true }, Modifier.fillMaxWidth(),
        variant = if (pull) ButtonVariant.Secondary else ButtonVariant.Primary, enabled = enabled && valid)
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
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
                    Row(Modifier.fillMaxWidth().heightIn(min = Layout.control).toggleable(followed, role = Role.Checkbox) { followed = it },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(followed, null, colors = CheckboxDefaults.colors(checkedColor = p.primary, uncheckedColor = p.secondaryText, checkmarkColor = p.primaryForeground))
                        SText("I’ve followed the checklist", Modifier.padding(start = Space.small))
                    }
                }
            }
        },
        confirmButton = {
            SButton(if (pull) "Pull now" else "Merge now", {
                report.confirmed(checklist, followed)?.let { request ->
                    confirming = false
                    store.launch { store.agents.git.run(request, report, store::ask) }
                }
            }, variant = ButtonVariant.Primary, enabled = enabled && (followed || checklist.isBlank()))
        },
        dismissButton = { SButton("Cancel", { confirming = false }, variant = ButtonVariant.Ghost) },
    )
}
