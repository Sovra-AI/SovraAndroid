package ai.sovra.remote.ui

import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The gallery. Tiles, or rows while an item is read beside it: see [showsRows].
 * It measures its own space, so every page that shows it gets the right one without asking.
 */
@Composable
internal fun LibraryBrowser(
    store: RemoteStore,
    project: String?,
    search: String,
    onSearchChange: (String) -> Unit,
    filter: LibraryKind?,
    onFilterChange: (LibraryKind?) -> Unit,
    scope: LibraryProject?,
    onScopeChange: (LibraryProject?) -> Unit,
    selectedKey: Any?,
    refresh: Int,
    onRefresh: () -> Unit,
    confirmation: String?,
    onDismissConfirmation: () -> Unit,
    disabled: Boolean,
    computer: () -> Unit,
    onProjectsLoaded: (List<LibraryProject>) -> Unit,
    make: (Make) -> Unit = {},
    onSelect: (SelectedWork) -> Unit,
) {
    var choosingProject by remember { mutableStateOf(false) }
    val memory = remember(store) { artifactMemory(store) }
    val request = LibraryQuery(project ?: scope?.id, filter, search.trim())
    val listing = remember(memory, request, refresh) { memory.listing(request, refresh) }
    val showsMakes = showsMakes(project, scope?.id, filter, search, selectedKey != null)
    // The lines over the items differ with and without a reader beside them, so the place is kept without them.
    val over by rememberUpdatedState(listOf(confirmation != null, listing.page?.notice != null, showsMakes).count { it })
    val grid = remember(memory) { LazyGridState(firstLine(memory.firstItem, over), memory.firstOffset) }
    val tabs = remember(memory) { ScrollState(memory.tabsScrolled) }
    DisposableEffect(memory) {
        memory.lists++
        onDispose { memory.lists-- }
    }
    LaunchedEffect(memory, grid, tabs) {
        snapshotFlow { Triple(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset, tabs.value) }.collect { (item, offset, tab) ->
            memory.firstItem = listPlace(item, offset, over)
            memory.firstOffset = if (memory.firstItem == 0) 0 else offset
            memory.tabsScrolled = tab
        }
    }
    LaunchedEffect(memory, store) {
        store.state.map { it.phase == Phase.Connected }.distinctUntilChanged().collect { if (it) memory.previews.reachable() }
    }
    LaunchedEffect(listing, listing.offset) {
        // Taken over from the page this one replaced: already read, and already where it was left.
        if (!listing.loading) {
            listing.page?.let { onProjectsLoaded(it.projects) }
            return@LaunchedEffect
        }
        if (listing.offset == 0L) {
            grid.scrollToItem(0)
            if (request.search.isNotBlank()) delay(300)
        }
        val next = request.copy(offset = listing.offset)
        val reply = store.library(next)
        // A read this page gave up on answers "reconnect", which is not true of the computer.
        currentCoroutineContext().ensureActive()
        if (reply is Outcome.Ok) {
            memory.previews.reachable()
            onProjectsLoaded(reply.value.projects)
            if (scope != null) {
                val updated = reply.value.projects.firstOrNull { it.id == scope.id } ?: scope
                if (updated != scope) onScopeChange(updated)
            }
        }
        listing.answered(next, reply)
    }

    val projects = listing.page?.projects.orEmpty()
    val names = remember(projects) { projects.associate { it.id to it.name } }
    val now = rememberNow(60_000)
    val refreshAll = { memory.previews.allowAgain(); onRefresh() }

    val controls: @Composable ColumnScope.() -> Unit = {
        val p = LocalPalette.current
        FloatingBar {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SearchBox(
                    search,
                    { if (it.codePointCount(0, it.length) <= 128 && it.none(Char::isISOControl)) onSearchChange(it) },
                    "Search artifacts",
                    Modifier.weight(1f),
                )
                if (project == null) {
                    IconAction(
                        SovraIcons.Folder,
                        "Filter by project, ${scope?.name ?: "All projects"}",
                        { choosingProject = true },
                        tint = if (scope == null) p.text else p.glassLink,
                    )
                }
                IconAction(SovraIcons.Refresh, "Refresh library", refreshAll, enabled = !disabled)
            }
            if (project == null && scope != null) {
                Row(Modifier.padding(start = Space.medium), verticalAlignment = Alignment.CenterVertically) {
                    SText("In ${scope.name}", Modifier.weight(1f, fill = false), style = Type.label.copy(color = p.glassLink), maxLines = 2)
                    IconAction(SovraIcons.Close, "Show all projects", { onScopeChange(null) })
                }
            }
            ArtifactTabs(filter, tabs, onFilterChange)
        }
    }
    if (choosingProject) {
        LibraryPicker("Filter by project", dismiss = { choosingProject = false }) {
            item { ListRow("All projects", selected = scope == null) { onScopeChange(null); choosingProject = false } }
            items(projects) { row ->
                ListRow(row.name, selected = row.id == scope?.id) { onScopeChange(row); choosingProject = false }
            }
        }
    }
    PageUnderBar(grid, grid::toTop, controls, Modifier.fillMaxSize()) { room -> BoxWithConstraints {
        val rows = showsRows(selectedKey != null, maxWidth.value)
        val columns = if (rows) 1 else galleryColumns(maxWidth.value, LocalDensity.current.fontScale)
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            Modifier.fillMaxSize(),
            state = grid,
            contentPadding = room,
            horizontalArrangement = Arrangement.spacedBy(TILE_GAP.dp),
            verticalArrangement = Arrangement.spacedBy(if (rows) Space.hair else TILE_GAP.dp),
        ) {
            confirmation?.let { line { NoticeBanner(Tone.Info, it, onDismissConfirmation) } }
            listing.page?.notice?.let { line { NoticeBanner(Tone.Warning, it) } }
            if (showsMakes) line { MakeRow(!disabled, make) }
            items(listing.locations, key = { it.item.key }, contentType = { rows }) { work ->
                val item = work.item
                val caption = artifactCaption(item, now)
                val places = item.projects.mapNotNull { names[it] }
                val memberships = places.joinToString(" · ")
                if (rows) {
                    ArtifactRow(item, caption, memberships, selectedKey == item.key) { onSelect(work) }
                } else {
                    LoadPreview(store, memory.previews, grid, listing, work, disabled)
                    ArtifactTile(
                        item, tileCaption(item, places, now), listOf(caption, memberships).filter(String::isNotEmpty).joinToString(" · "),
                        memory.previews.lines(item),
                    ) { onSelect(work) }
                }
            }
            if (listing.locations.isEmpty() && !listing.loading && listing.problem == null) line {
                SText(
                    if (filter != null || search.isNotBlank()) "Nothing matches these filters." else "No artifacts yet. Save a reply or add files on your computer.",
                    Modifier.padding(vertical = Space.small),
                    tone = TextTone.Secondary,
                )
            }
            if (!listing.loading && listing.problem == null) listing.page?.next?.let { next ->
                line { SButton("Show more", { listing.more(next) }, Modifier.fillMaxWidth(), enabled = !disabled) }
            }
            if (listing.loading) line { SText("Loading…", Modifier.padding(vertical = Space.small), tone = TextTone.Secondary) }
            listing.problem?.let { message ->
                line {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        Retry(message, disabled, refreshAll)
                        SButton("Open on your computer", computer, enabled = !disabled)
                    }
                }
            }
        }
    } }
}

/** How far the first line is above where it rests, just under the bar. */
private fun LazyGridState.toTop(): Int {
    val seen = layoutInfo
    if (seen.totalItemsCount == 0) return 0
    return seen.visibleItemsInfo.firstOrNull { it.index == 0 }?.let { -it.offset.y } ?: Int.MAX_VALUE
}

/** Something that takes the whole width, whatever the number of tiles beside each other. */
private fun LazyGridScope.line(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

/** Reads the tile's first lines once it is on screen. Off screen, one still waiting its turn is dropped. */
@Composable
private fun LoadPreview(store: RemoteStore, previews: PreviewLoader, grid: LazyGridState, listing: Listing, work: SelectedWork, disabled: Boolean) {
    val key = work.item.key
    // Tiles are prepared ahead of the scroll, so being composed is not yet being seen.
    val visible by remember(grid, key) { derivedStateOf { grid.layoutInfo.visibleItemsInfo.any { it.key == key } } }
    val held by rememberUpdatedState(disabled)
    LaunchedEffect(previews, previews.round, listing, key, work.item.updated, visible) {
        if (!visible) return@LaunchedEffect
        // A tile that only flies past asks for nothing.
        delay(200)
        snapshotFlow { previewMayLoad(visible, listing.loading, held) }.first { it }
        previews.load(work.item) { store.libraryItem(work.item, 0, work.page.project, Priority.Background) }
    }
}

@Composable
private fun LibraryPicker(title: String, dismiss: () -> Unit, entries: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = LocalPalette.current.surface,
        title = { SText(title, style = Type.sectionTitle) },
        text = {
            LazyColumn(
                Modifier.dismissKeyboardOnTapOrScroll(),
                verticalArrangement = Arrangement.spacedBy(Space.small),
                content = entries,
            )
        },
        confirmButton = { SButton("Cancel", dismiss) },
    )
}

@Composable
internal fun WorkReader(
    store: RemoteStore,
    selected: SelectedWork,
    projects: List<LibraryProject>,
    disabled: Boolean,
    close: () -> Unit,
    changed: (String) -> Unit,
    embedded: Boolean = false,
    savedOffsets: List<Long>? = null,
    onOffsetsChange: ((List<Long>) -> Unit)? = null,
    backLabel: String = "Back to artifacts",
) {
    val work = selected.item
    val clipboard = LocalClipboardManager.current
    var localOffsets by remember(work.key) { mutableStateOf(listOf(0L)) }
    val offsets = savedOffsets ?: localOffsets
    val setOffsets: (List<Long>) -> Unit = { next ->
        if (onOffsetsChange != null) onOffsetsChange(next) else localOffsets = next
    }
    val offset = offsets.lastOrNull() ?: 0L
    var retry by remember(work.key) { mutableIntStateOf(0) }
    val memory = remember(store) { artifactMemory(store) }
    // Folding swaps the full page for the pane beside the list: carry on with what was already read.
    val kept = remember(work.key, offset) { memory.part(work, selected.page.project, offset) }
    val scroll = remember(work.key, offset) { ScrollState(0) }
    var content by remember(work.key, offset, retry) {
        mutableStateOf<Outcome<LibraryText>?>(kept?.takeIf { retry == 0 }?.let { Outcome.Ok(it.text) })
    }
    var managing by remember(work.key) { mutableStateOf(false) }
    var confirm by remember(work.key) { mutableStateOf<LibraryProject?>(null) }
    var changing by remember(work.key) { mutableStateOf(false) }
    var linkError by remember(work.key) { mutableStateOf<String?>(null) }
    var copied by remember(work.key, offset) { mutableStateOf(false) }
    val recording = work.kind == LibraryKind.Recording

    LaunchedEffect(work.key, offset, retry) {
        if (!recording && content == null) {
            val reply = store.libraryItem(selected.item, offset, selected.page.project)
            currentCoroutineContext().ensureActive()
            if (reply is Outcome.Ok) memory.keep(ReadPart(work, selected.page.project, offset, reply.value))
            content = reply
        }
    }
    DisposableEffect(memory) {
        memory.readers++
        onDispose { memory.readers-- }
    }
    LaunchedEffect(scroll) {
        // Folding changes the width, so the place is kept as a share of the length.
        val from = kept?.progress ?: 0f
        val length = snapshotFlow { scroll.maxValue }.first { it != Int.MAX_VALUE }
        if (from > 0f) scroll.scrollTo((from * length).roundToInt())
        snapshotFlow { if (scroll.maxValue in 1 until Int.MAX_VALUE) scroll.value.toFloat() / scroll.maxValue else 0f }
            .collect { memory.part(work, selected.page.project, offset)?.progress = it }
    }

    BackHandler { if (!changing) close() }

    val text = (content as? Outcome.Ok)?.value?.text
    val actions = buildList {
        if (!text.isNullOrBlank() && !holdsPairingLink(text)) add(
            ReaderAction(SovraIcons.Copy, "Copy", "Copy text", enabled = true) {
                runCatching {
                    clipboard.setText(AnnotatedString(text))
                    copied = true
                }
            },
        )
        if (work.kind == LibraryKind.Saved && projects.isNotEmpty()) add(
            ReaderAction(
                SovraIcons.Folder,
                if (changing) "Updating…" else "Projects",
                if (changing) "Updating…" else if (work.projects.isEmpty()) "Add to project" else "Manage projects",
                enabled = !disabled && !changing,
            ) { managing = true },
        )
    }
    // Beside the bar, so the answer to a press at the end of a long text is seen.
    val notices: @Composable () -> Unit = {
        linkError?.let { message ->
            NoticeBanner(Tone.Warning, message) { linkError = null }
            // A quiet button is see-through, and the text runs on behind this one.
            Box(Modifier.clip(RoundedCornerShape(Radius.field)).background(LocalPalette.current.canvas).pointerInput(Unit) {}) {
                SButton("Refresh library", { changed("Refreshed library.") }, enabled = !disabled && !changing)
            }
        }
        if (copied) NoticeBanner(Tone.Success, "Copied to clipboard.") { copied = false }
    }
    val now = rememberNow(60_000)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val stacked = barStacks(maxHeight.value)
        val bar: @Composable ColumnScope.() -> Unit = {
            if (embedded) {
                FloatingBar {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // The page beside it has the arrow back.
                        IconAction(SovraIcons.Close, "Close", close, enabled = !changing)
                        Spacer()
                        actions.forEach { IconAction(it.icon, it.says, it.run, enabled = it.enabled) }
                    }
                }
                notices()
            } else {
                notices()
                if (actions.isNotEmpty()) FloatingBar { ReaderBar(actions, stacked) }
            }
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            // Beside the list the bar over the text has the way back, and the list has the bird.
            if (!embedded) PageHeading(back = { IconAction(SovraIcons.Back, backLabel, close, enabled = !changing) }) {
                Box(
                    // The word beside the arrow goes back too. A screen reader has the arrow for it.
                    Modifier.clearAndSetSemantics {}.heightIn(min = Layout.control).clickable(enabled = !changing, onClick = close).padding(end = Space.medium),
                    contentAlignment = Alignment.CenterStart,
                ) { SText(backWord(backLabel), style = Type.label, tone = TextTone.Secondary) }
            }
            PageUnderBar(
                scroll,
                toEdge = { if (embedded) scroll.value else scroll.maxValue - scroll.value },
                bar = bar,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                atBottom = !embedded,
                showFor = linkError,
            ) { room -> key(work.key, offset) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    Readable {
                        Column(Modifier.fillMaxWidth().padding(room), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                            SText(work.title.ifBlank { work.kind.label }, Modifier.semantics { heading() }, style = Type.title)
                            SText(
                                (listOf(artifactCaption(work, now)) + projects.filter { it.id in work.projects }.map { it.name }).joinToString(" · "),
                                style = Type.caption,
                                tone = TextTone.Secondary,
                            )
                            if (recording) {
                                SText("Play on computer", style = Type.sectionTitle)
                                SText("Open Artifacts → Recordings on your computer. Audio and video stay there.")
                            } else when (val result = content) {
                                null -> SText("Opening…", tone = TextTone.Secondary)
                                is Outcome.Failed -> Retry(result.message, disabled) { retry++ }
                                is Outcome.Ok -> {
                                    if (offsets.size > 1 || result.value.next != null) {
                                        SText("Part ${offsets.size}", style = Type.caption, tone = TextTone.Secondary)
                                    }
                                    if (offsets.size > 1) SButton("Previous part", { setOffsets(offsets.dropLast(1)) })
                                    val words = result.value.text
                                    when {
                                        words.isBlank() -> SText("No text to show.")
                                        readsAsDocument(work.kind, work.detail) -> SelectionContainer {
                                            // One selection over all of it, so that it can run from one paragraph into the next.
                                            Markdown(if (offset == 0L) withoutTitle(words, work.title) else words, selectable = false)
                                        }
                                        else -> SelectionContainer { SText(words) }
                                    }
                                    result.value.next?.let { next ->
                                        SButton("Next part", { setOffsets(offsets + next) }, enabled = !disabled)
                                    }
                                }
                            }
                        }
                    }
                }
            } }
        }
    }

    if (managing) {
        var search by remember { mutableStateOf("") }
        LibraryPicker("Manage projects", dismiss = { managing = false }) {
            item { SearchBox(search, { search = it }, "Find a project") }
            items(projects.filter { it.name.contains(search.trim(), true) }) { project ->
                val origin = project.id == work.origin
                val linked = project.id in work.projects
                ListRow(
                    project.name,
                    when {
                        origin -> "Saved here · Always included"
                        linked -> "Remove link"
                        else -> "Add to project"
                    },
                    enabled = !origin,
                    selected = linked,
                    chevron = !origin,
                ) {
                    managing = false
                    confirm = project
                }
            }
        }
    }
    confirm?.let { project ->
        val add = project.id !in work.projects
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = LocalPalette.current.surface,
            title = { SText(if (add) "Add to ${project.name}?" else "Remove from ${project.name}?", style = Type.sectionTitle) },
            text = {
                SText(
                    if (add) "Chats in this project will be able to use “${work.title}”."
                    else "This removes the link to “${work.title}”. Your saved work stays in Artifacts.",
                )
            },
            dismissButton = { SButton("Cancel", { confirm = null }) },
            confirmButton = {
                SButton(
                    if (add) "Add to project" else "Remove link",
                    {
                        confirm = null
                        linkError = null
                        changing = true
                        store.launch {
                            val result = store.linkWork(selected.page, work, project, add)
                            changing = false
                            when (result) {
                                is Outcome.Ok -> changed(if (add) "Added to ${project.name}." else "Removed from ${project.name}.")
                                is Outcome.Failed -> linkError = result.message
                            }
                        }
                    },
                    variant = ButtonVariant.Primary,
                    enabled = !disabled && !changing,
                )
            },
        )
    }
}
