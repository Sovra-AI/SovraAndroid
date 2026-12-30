/*
 * Where work begins: a request that waits for its project, a folder for a new one, or nothing
 * open yet. One main action at a time, and nothing is made on the computer before it is chosen.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.CodeFolderDraft
import ai.sovra.remote.protocol.CodeFolderReview
import ai.sovra.remote.protocol.CodeStart
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.openCodeFolder
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.ref
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

@Composable
internal fun Start(store: RemoteStore, start: CodeStart, busy: Boolean, press: (UiElement) -> Unit, topRoom: Dp, bottomRoom: Dp, onProjects: () -> Unit) {
    // What was typed or chosen here stays with the request it is for, also after another page.
    val draft = remember(store, start.request) { CodeFolderDraft(store.drafts, start.request) }
    var folder by rememberSaveable(start.request) { mutableStateOf(draft.folder.orEmpty()) }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var filled by rememberSaveable(start.request) { mutableStateOf<String?>(null) }
    val choose: (String) -> Unit = {
        folder = it
        filled = null
        draft.folder = it
    }
    val saving = start.sends && start.folder != null
    LaunchedEffect(start.review?.folder) {
        start.review?.let { folder = it.folder; browsing = false }
    }
    LaunchedEffect(start.suggested, saving) {
        val offered = start.suggested.takeIf { saving }
        if (offered != null && (folder.isBlank() || folder == filled)) {
            folder = offered
            filled = offered
        }
    }
    if (browsing && start.review == null) return Box(Modifier.fillMaxSize().padding(top = topRoom, bottom = clearOf(bottomRoom))) {
        FolderPicker(store, live = !busy, madeLater = true, onClose = { browsing = false }) {
            choose(it.path)
            browsing = false
            null
        }
    }
    val open: () -> Unit = {
        val path = folder
        if (path.isNotBlank()) store.launch { if (store.perform { openCodeFolder(it, path) }) draft.folder = null }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = Layout.readable).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = Space.compact, end = Space.compact, top = topRoom + Space.small, bottom = bottomRoom + Space.large),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            SText(
                when {
                    saving -> "Where should this be saved?"
                    start.request != null -> "Where should the helper build this?"
                    else -> "What do you want to build?"
                },
                Modifier.semantics { heading() },
                style = Type.pageTitle,
            )
            start.request?.let { WaitingRequest(it, start.sends) }
            when {
                start.review != null -> NewFolderReview(start.review, busy) { button ->
                    store.launch { store.perform { pressInCode(it, button.ref(), start.review) } }
                }
                saving -> Saving(start, folder, choose, busy, press, onBrowse = { browsing = true }, onStart = open, onProjects)
                else -> Choosing(start, folder, choose, busy, press, onBrowse = { browsing = true }, onOpen = open, onProjects)
            }
        }
    }
}

@Composable
private fun WaitingRequest(request: String, sends: Boolean) = OneGround {
    Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        SText("Your request", style = Type.caption, tone = TextTone.Secondary)
        SText(request)
        SText(
            if (sends) "The helper starts on it as soon as you choose a folder." else "Open a project and it will be waiting in the message box.",
            style = Type.caption,
            tone = TextTone.Secondary,
        )
    }
}

/** The folder is not there. Nothing else can be pressed until this is answered. */
@Composable
private fun NewFolderReview(review: CodeFolderReview, busy: Boolean, answer: (UiElement) -> Unit) {
    SText("This folder doesn’t exist. Create it?", style = Type.sectionTitle)
    SText(review.folder)
    WideButton("Create the folder", { answer(review.create) }, main = true, enabled = !busy && review.create.disabled != true)
    WideButton("Cancel", { answer(review.cancel) }, enabled = !busy && review.cancel.disabled != true)
}

/** A new project for a request from chat: a place is suggested, and it starts there with one tap. */
@Composable
private fun Saving(
    start: CodeStart, folder: String, onFolder: (String) -> Unit, busy: Boolean, press: (UiElement) -> Unit,
    onBrowse: () -> Unit, onStart: () -> Unit, onProjects: () -> Unit,
) {
    SText("Your new project gets a folder of its own on your computer. Keep this one or choose another place. Nothing is made until you start.", tone = TextTone.Secondary)
    FolderBox(folder, onFolder, onStart)
    if (folder.isNotBlank()) SText("It will be saved in ${folder.trim()}", Modifier.padding(horizontal = Space.small), style = Type.caption, tone = TextTone.Secondary)
    WideButton("Start here", onStart, main = true, enabled = !busy && folder.isNotBlank())
    WideButton("Choose another folder…", onBrowse, enabled = !busy)
    start.keepWorking?.let { keep -> WideButton(keep.label, { press(keep.element) }, enabled = !busy) }
    WideButton("Choose one of your projects", onProjects, enabled = !busy)
    if (start.request != null) NotSent()
}

@Composable
private fun NotSent() = SText(REQUEST_WAITS_ON, Modifier.padding(horizontal = Space.small), style = Type.caption, tone = TextTone.Secondary)

@Composable
private fun Choosing(
    start: CodeStart, folder: String, onFolder: (String) -> Unit, busy: Boolean, press: (UiElement) -> Unit,
    onBrowse: () -> Unit, onOpen: () -> Unit, onProjects: () -> Unit,
) {
    if (start.request == null) SText("Open a project. Then tell the helper what you want, and it writes the code on your computer.", tone = TextTone.Secondary)
    start.keepWorking?.let { keep -> WideButton(keep.label, { press(keep.element) }, main = true, enabled = !busy) }
    WideButton(if (start.request != null) "Choose another project" else "Choose one of your projects", onProjects, main = start.keepWorking == null, enabled = !busy)
    if (start.request != null && start.sends) NotSent()
    if (start.folder == null) return
    GroupTitle("Or start in a folder")
    WideButton("Choose a folder…", onBrowse, enabled = !busy)
    SText("Browse your computer or type a folder path. Check the location before opening it.", Modifier.padding(horizontal = Space.small), style = Type.caption, tone = TextTone.Secondary)
    FolderBox(folder, onFolder, onOpen)
    WideButton("Open this folder", onOpen, enabled = !busy && folder.isNotBlank())
}

@Composable
private fun FolderBox(folder: String, onFolder: (String) -> Unit, onOpen: () -> Unit) =
    SearchBox(folder, onFolder, "~/Projects/my-app", onSearch = onOpen, icon = SovraIcons.Folder, clearLabel = "Clear the folder")

@Composable
private fun WideButton(label: String, onClick: () -> Unit, main: Boolean = false, enabled: Boolean) =
    SButton(label, onClick, Modifier.fillMaxWidth(), variant = if (main) ButtonVariant.Primary else ButtonVariant.Secondary, enabled = enabled, pill = true)
