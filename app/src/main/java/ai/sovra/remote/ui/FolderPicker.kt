/*
 * Choosing a folder on the computer, the way a file explorer does: the folder you are in, a
 * way up, shortcuts, and the folders inside. At the bottom the two things to do with it.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.FolderBrowser
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.Folder
import ai.sovra.remote.protocol.FolderListing
import ai.sovra.remote.protocol.folderNameProblem
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** What was chosen: a folder, or a new one by this name inside it. */
data class ChosenFolder(val folder: Folder, val newFolder: String?) {
    val label: String get() = if (newFolder == null) folder.name else "$newFolder · new, in ${folder.name}"

    /** The folder the project is in, also when it was still to be made. The computer may be a Windows one. */
    val path: String get() = if (newFolder == null) folder.path else {
        val separator = if ('/' in folder.path) "/" else "\\"
        folder.path.removeSuffix(separator) + separator + newFolder
    }

    /** Only a repository can be copied, and there is nothing yet in a folder still to be made. */
    val canCopy: Boolean get() = newFolder == null && folder.repository
}

/**
 * @param madeLater a new folder is made when the agent starts, not now.
 * @param onChoose returns why it did not work, or null when it did (then this screen is gone).
 */
@Composable
fun FolderPicker(store: RemoteStore, live: Boolean, madeLater: Boolean, onClose: () -> Unit, onChoose: suspend (ChosenFolder) -> String?) {
    val browser = remember(store) { FolderBrowser(store::folders) }
    val state by browser.state.collectAsState()
    var naming by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<String?>(null) }
    val go: (String?) -> Unit = { path ->
        refused = null
        store.launch { browser.open(path) }
    }
    LaunchedEffect(browser) { browser.open(null) }
    val listing = state.listing
    val up = listing?.parent
    BackHandler {
        when {
            choosing -> Unit
            naming -> { naming = false; refused = null }
            up != null && !state.loading -> go(up)
            else -> onClose()
        }
    }
    val choose: (ChosenFolder) -> Unit = { chosen ->
        choosing = true
        refused = null
        store.launch {
            try { refused = onChoose(chosen) } finally { choosing = false }
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
            IconAction(SovraIcons.Close, "Close folders", onClose)
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading(); liveRegion = LiveRegionMode.Polite }) {
                SText(listing?.here?.name ?: "Choose a folder", style = Type.sectionTitle, maxLines = 1)
                if (listing != null) SText(listing.here.path, style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
            }
            if (listing != null && (state.loading || choosing)) {
                CircularProgressIndicator(Modifier.size(20.dp).semantics { contentDescription = "Working" }, color = LocalPalette.current.ring, strokeWidth = 2.dp)
            }
        }
        if (listing == null) {
            NoFolders(state.loading, state.tooOld, state.problem) { store.launch { browser.retry() } }
            return@Column
        }
        val enabled = live && !state.loading && !choosing
        key(listing.here.path) { Folders(listing, enabled && !naming, state.problem, go, Modifier.weight(1f)) { store.launch { browser.retry() } } }
        refused?.let { Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { NoticeBanner(Tone.Warning, it) } }
        if (naming) NewFolder(
            name, { name = it; refused = null }, listing.here.name, madeLater, enabled,
            onCancel = { naming = false; refused = null },
            onDone = { choose(ChosenFolder(listing.here, name.trim())) },
        )
        else Actions(enabled, { choose(ChosenFolder(listing.here, null)) }, { naming = true; refused = null })
    }
}

@Composable
private fun NoFolders(loading: Boolean, tooOld: Boolean, problem: String?, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(Space.large).semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val centred = Type.body.copy(textAlign = TextAlign.Center)
        if (loading || (problem == null && !tooOld)) {
            CircularProgressIndicator(color = LocalPalette.current.ring)
            SText("Asking your computer for its folders…", style = centred, tone = TextTone.Secondary)
            return@Column
        }
        if (tooOld) {
            SIcon(SovraIcons.Computer, null, tint = LocalPalette.current.link, size = 36.dp)
            SText("Update Sovra on your computer to choose folders here", style = Type.sectionTitle.copy(textAlign = TextAlign.Center))
            SText("Projects you have already opened there still work.", style = centred, tone = TextTone.Secondary)
        } else SText(problem.orEmpty(), style = centred, tone = TextTone.Secondary)
        SButton("Try again", onRetry)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Folders(listing: FolderListing, enabled: Boolean, problem: String?, go: (String?) -> Unit, modifier: Modifier, onRetry: () -> Unit) {
    val totalRows = (if (listing.parent != null) 1 else 0) + listing.folders.size
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = Space.small), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        if (problem != null) item("problem") {
            Column(
                Modifier.padding(bottom = Space.small).semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(Space.compact),
            ) {
                NoticeBanner(Tone.Warning, problem)
                SButton("Try again", onRetry, variant = ButtonVariant.Ghost, enabled = enabled)
            }
        }
        val places = listing.places.filter { it.path != listing.here.path }
        if (places.isNotEmpty()) item("places") {
            FlowRow(
                Modifier.padding(bottom = Space.small),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                places.forEach { place ->
                    SButton(place.name, { go(place.path) }, compact = true, pill = true, enabled = enabled, hint = "Go to ${place.name}")
                }
            }
        }
        listing.parent?.let { parent ->
            item("up") {
                GroupedRow(
                    title = "Up one folder",
                    icon = SovraIcons.Up,
                    enabled = enabled,
                    hint = "Go to the folder around this one",
                    position = groupPosition(0, totalRows),
                    showDivider = listing.folders.isNotEmpty(),
                ) { go(parent) }
            }
        }
        itemsIndexed(listing.folders, key = { _, folder -> "folder:${folder.path}" }) { index, folder ->
            val rowIndex = if (listing.parent != null) index + 1 else index
            GroupedRow(
                title = folder.name,
                subtitle = if (folder.repository) "Project" else null,
                icon = if (folder.repository) SovraIcons.Code else SovraIcons.Folder,
                chevron = true,
                enabled = enabled,
                hint = "Look inside",
                position = groupPosition(rowIndex, totalRows),
                showDivider = index < listing.folders.lastIndex,
            ) { go(folder.path) }
        }
        if (listing.folders.isEmpty()) item("empty") {
            SText("There are no folders in here.", Modifier.fillMaxWidth().padding(vertical = Space.large), style = Type.body.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary)
        }
        if (listing.more) item("more") {
            SText("Only the first ${listing.folders.size} folders show here. The rest are on your computer.", Modifier.padding(top = Space.small), style = Type.caption, tone = TextTone.Muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(enabled: Boolean, onOpen: () -> Unit, onNew: () -> Unit) {
    FlowRow(
        Modifier.padding(bottom = Space.small),
        horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SButton("Open this folder", onOpen, variant = ButtonVariant.Primary, enabled = enabled, hint = "Use this folder as the project")
        SButton("New project here", onNew, enabled = enabled, hint = "Name a new folder to make in this one")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewFolder(name: String, onName: (String) -> Unit, parent: String, madeLater: Boolean, enabled: Boolean, onCancel: () -> Unit, onDone: () -> Unit) {
    val problem = folderNameProblem(name.trim())
    Card(Modifier.padding(bottom = Space.small)) {
        SText("New project in $parent", style = Type.label)
        // One line: a name has no line breaks.
        WordsBox(name, { onName(it.replace("\n", "")) }, "For example: My shop", "Name of the new project")
        when {
            problem != null && name.isNotBlank() -> SText(problem, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.caption, tone = TextTone.Danger)
            madeLater -> SText("Check the folder on the next screen before starting.", style = Type.caption, tone = TextTone.Secondary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            SButton(if (madeLater) "Use this name" else "Create project", onDone, variant = ButtonVariant.Primary, enabled = enabled && problem == null)
            SButton("Cancel", onCancel, variant = ButtonVariant.Ghost)
        }
    }
}
