/* Git: branches, worktrees and history, as far as the computer shows them, and what it offers to pull or merge. */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentProject
import ai.sovra.remote.protocol.CodeGitMap
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.fillCodeBox
import ai.sovra.remote.protocol.projectLabel
import ai.sovra.remote.protocol.ref
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * Git of the open project, or of another one, on the app's own page. Nothing is pressed on the
 * computer's screen for it.
 */
@Composable
internal fun OwnGitPart(store: RemoteStore, place: PartPlace, board: AgentBoard, folder: String, live: Boolean, onProject: (String) -> Unit) {
    // The answer comes with what the computer says of its projects, and that is read more often for as long as one is awaited.
    val git by store.agents.git.state.collectAsState()
    DisposableEffect(store, git.waiting) {
        store.agents.watching = git.waiting
        onDispose { store.agents.watching = false }
    }
    ProjectGitPage(store, board, folder, live, away = null, place = place, projects = {
        if (board.projects.size > 1) PillRow {
            board.projects.forEach { project ->
                val name = board.projectLabel(project)
                ChoicePill(name, project.folder == folder, live, hint = "Show Git for $name") { onProject(project.folder) }
            }
        }
    }, close = place.onBack)
}

/** The computer does not say which project is open: whose Git shows is chosen here. */
@Composable
internal fun ChooseGitPart(place: PartPlace, board: AgentBoard, projects: List<AgentProject>, onProject: (String) -> Unit) = ScrollingPartPage(place) {
    if (projects.isEmpty()) return@ScrollingPartPage NothingHere("No projects yet", "Start a session in a folder first. Its branches and worktrees show here then.")
    GroupTitle("Choose a project to see its Git branches and worktrees")
    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        projects.forEach { project ->
            val name = board.projectLabel(project)
            GitAction(name, SovraIcons.Folder, true, project.folder.takeUnless { it == name }, hint = "Show Git for $name") { onProject(project.folder) }
        }
    }
}

/** What the computer's own Git page shows, for a computer that cannot be asked for it. */
@Composable
internal fun GitPart(
    store: RemoteStore, place: PartPlace, git: CodeGitMap?, available: Boolean, busy: Boolean,
    press: (UiElement) -> Unit, onOpenOnComputer: () -> Unit,
) {
    if (git == null && available) return PartPage(place) {
        CodeWaiting("Opening Git branches and history…", Modifier.padding(bottom = place.endRoom), spinning = busy) { SButton("Open Git view", onOpenOnComputer, pill = true, enabled = !busy) }
    }
    ScrollingPartPage(place) {
        if (git == null) {
            NothingHere("Git history isn’t available for this screen", "Open a Git project on your computer to inspect branches, worktrees and history here.")
            return@ScrollingPartPage
        }
        fun ready(element: UiElement) = !busy && element.disabled != true
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
            val search = git.search
            if (search == null) Spacer(Modifier.weight(1f)) else {
                var words by rememberSaveable(search.target) { mutableStateOf("") }
                SearchBox(
                    words, { words = it }, "Find a branch, folder, session or commit", Modifier.weight(1f), enabled = ready(search),
                    onSearch = {
                        val text = words
                        store.launch { store.perform { fillCodeBox(it, search.ref(), text) } }
                    },
                )
            }
            git.refresh?.let { IconAction(SovraIcons.Refresh, "Refresh Git branches and worktrees", { press(it) }, enabled = ready(it)) }
        }
        if (git.projectButtons.isNotEmpty()) PillRow {
            git.projectButtons.forEach { project -> SButton(project.label, { press(project.element) }, pill = true, enabled = ready(project.element)) }
        }
        if (git.filters.isNotEmpty()) PillRow {
            git.filters.forEach { filter -> ChoicePill(filter.label, filter.chosen, ready(filter.element)) { press(filter.element) } }
        }
        git.status?.let { SText(it, Modifier.padding(horizontal = Space.small), tone = TextTone.Secondary) }
        if (git.reviewMode) NoticeBanner(Tone.Info, GIT_REVIEW_THERE)
        if (git.reviewPull != null || git.reviewMerges.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            GroupTitle("Actions")
            git.reviewPull?.let { GitAction("Review pull", SovraIcons.Refresh, ready(it)) { press(it) } }
            git.reviewMerges.forEach { merge -> GitAction(merge.label, CodeIcons.Branch, ready(merge.element)) { press(merge.element) } }
        }
        SText(GIT_HISTORY_THERE, Modifier.padding(horizontal = Space.small), tone = TextTone.Secondary)
    }
}

internal const val GIT_REVIEW_THERE = "A Git review is open on your computer. Finish or close it there."
internal const val GIT_HISTORY_THERE = "The whole history of saves and branches shows on your computer. The search and the filters here change what it shows there."

@Composable
private fun GitAction(label: String, icon: ImageVector, enabled: Boolean, about: String? = null, hint: String = label, onClick: () -> Unit) = PageRow(
    onClick, hint, enabled = enabled,
    lead = { SIcon(icon, null, tint = LocalPalette.current.link, size = 20.dp) },
    end = { SIcon(SovraIcons.Chevron, null, Modifier.padding(end = 12.dp), tint = LocalPalette.current.mutedText, size = Space.medium) },
) {
    SText(label)
    about?.let { SText(it, style = Type.caption, tone = TextTone.Secondary, maxLines = 2) }
}
