/*
 * Knowledge, opened from More: one calm page with a search for everything, and a page of its own
 * for each part. What is opened stands over its list, or beside it where the app has the room.
 * It works while Sovra's window on the computer is closed. What a phone may not do is said in
 * words, with the way to the computer's own page.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.KnowledgeBook
import ai.sovra.remote.data.KnowledgeNotice
import ai.sovra.remote.data.KnowledgeState
import ai.sovra.remote.data.NEW
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.UnsavedWords
import ai.sovra.remote.data.about
import ai.sovra.remote.protocol.DetailChat
import ai.sovra.remote.protocol.HitGroup
import ai.sovra.remote.protocol.KNOWLEDGE_UNSUPPORTED
import ai.sovra.remote.protocol.KnowledgeChange
import ai.sovra.remote.protocol.KnowledgeHit
import ai.sovra.remote.protocol.KnowledgePart
import ai.sovra.remote.protocol.KnowledgeRef
import ai.sovra.remote.protocol.KnowledgeRow
import ai.sovra.remote.protocol.KnownFolder
import ai.sovra.remote.protocol.KnownLink
import ai.sovra.remote.protocol.KnownPerson
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.SavedDetail
import ai.sovra.remote.protocol.WaitingDetail
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** How often a folder that is being read is looked at. */
private const val LOOK_EVERY_MS = 5_000L

/** How long it is said that something was done. */
private const val DONE_MS = 8_000L

/** The round sign of somebody, where several stand beside each other. */
private val FACE = 52.dp

/**
 * What the pages of Knowledge work with.
 *
 * @property connected the computer answers, also while its window is closed.
 * @property whyNot why [computer], [chat] and [project] cannot be used now, as they need Sovra's
 *   window there. Null while they can. What leads to them rests meanwhile, and this stands under it.
 * @property back out of Knowledge.
 * @property computer to the computer's own page.
 * @property chat to the saved chat that a detail comes from.
 */
internal class KnowledgeUse(
    val book: KnowledgeBook,
    val places: KnowledgePlaces,
    val connected: Boolean,
    val whyNot: String?,
    val back: () -> Unit,
    val computer: () -> Unit,
    val chat: (DetailChat) -> Unit,
    val project: (LibraryProject) -> Unit,
) {
    fun open(part: KnowledgePart) {
        places.showAll(part)
        book.look(part)
    }

    fun tell() {
        places.tell()
        book.look(KnowledgePart.AboutYou)
    }

    fun goOn(key: String) = if (key == NEW) tell() else places.goOn(key)

    fun stepBack() {
        if (!places.back(book.state.value.search.open) { book.search("") }) back()
    }
}

@Composable
internal fun KnowledgePages(store: RemoteStore, use: KnowledgeUse) {
    val book = use.book
    val places = use.places
    val state by book.state.collectAsState()

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(book, use.connected) {
        // Also each time the person comes back to the app: meanwhile the computer went on.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val seen = book.state.value
            if (use.connected || seen.home == null) book.arrive(places.part, (places.front as? KnowledgeOpen.Item)?.let(seen::shown))
            // Words whose answer was lost are looked for as soon as the computer can be asked.
            if (use.connected) book.checkAll()
        }
    }
    LaunchedEffect(book, use.connected, state.foldersMove) {
        if (use.connected && state.foldersMove) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(LOOK_EVERY_MS)
                book.glance()
            }
        }
    }
    LaunchedEffect(places, state.removed) { places.forget(state) }
    LaunchedEffect(places, state.asNew) {
        val saved = state.asNew ?: return@LaunchedEffect
        if (places.toNew(state, saved)) book.look(KnowledgePart.AboutYou)
        book.wentToNew()
    }
    // What was done is said for a while. What was not stays until it is read.
    LaunchedEffect(book, state.notice) {
        if (state.notice?.good != true) return@LaunchedEffect
        delay(DONE_MS)
        book.dismissNotice()
    }
    val front = places.front
    LaunchedEffect(places, front) {
        // Leaving a detail ends a correction nothing was written in. Turning the phone does not leave it.
        val left = places.before
        places.before = (front as? KnowledgeOpen.Item)?.ref
        if (left != null && left.part == KnowledgePart.AboutYou && left != places.before) book.putDown(book.state.value.latest(left).id)
    }

    // The reader of saved work answers Back itself, as it does elsewhere.
    BackHandler(enabled = state.tooOld || front !is KnowledgeOpen.Work) { if (state.tooOld) use.back() else use.stepBack() }

    if (state.tooOld) {
        TooOld(use)
        return
    }
    val now = rememberNow(60_000)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = front != null && maxWidth >= PROJECT_SPLIT_WIDTH
        ProjectPanes(
            split, projectListWidth(maxWidth), open = front != null,
            list = {
                Readable(Modifier.fillMaxHeight()) {
                    val part = places.part
                    if (part == null) KnowledgeMain(use, state, now) else KnowledgePartPage(use, state, part, now)
                }
            },
            detail = {
                // Beside the list, the list says what was done.
                if (front != null) Readable(Modifier.fillMaxHeight()) { KnowledgeFront(store, use, state, front, split, now) }
            },
        )
    }
}

/** Under what the app says of the lost connection: what is still shown, and that writing goes on. */
@Composable
internal fun KnowledgeAway(book: KnowledgeBook) {
    val state by book.state.collectAsState()
    if (state.home != null && !state.tooOld) SText(KNOWLEDGE_AWAY, style = Type.caption, tone = TextTone.Secondary)
}

/** This computer's Sovra does not know the questions. Its own page is there all the same. */
@Composable
private fun TooOld(use: KnowledgeUse) = Column(Modifier.fillMaxSize()) {
    ProjectHeader("Knowledge", "Back to More", use.back, main = true)
    Quiet(KNOWLEDGE_UNSUPPORTED, icon = SovraIcons.Computer) {
        SButton(OPEN_ON_COMPUTER, use.computer, variant = ButtonVariant.Primary, enabled = use.whyNot == null, whyNot = use.whyNot)
        use.whyNot?.let { SText(it, style = Type.caption.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary) }
        SButton("Look again", use.book::refresh, variant = ButtonVariant.Ghost, enabled = use.connected)
    }
}

// ---------------------------------------------------------------------------------------
// The frame of every page here
// ---------------------------------------------------------------------------------------

/** How far the first line is above where it rests, just under the bar. */
private fun LazyListState.toTop(): Int {
    val seen = layoutInfo
    if (seen.totalItemsCount == 0) return 0
    return seen.visibleItemsInfo.firstOrNull { it.index == 0 }?.let { -it.offset } ?: Int.MAX_VALUE
}

/**
 * A heading, and the page under it. What floats over the top of the page is the search, where
 * there is one, and what was just done: seen wherever the person has scrolled to.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KnowledgeFrame(
    scroll: LazyListState,
    header: @Composable () -> Unit,
    notice: KnowledgeNotice?,
    dismiss: () -> Unit,
    bar: (@Composable ColumnScope.() -> Unit)? = null,
    rows: LazyListScope.() -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val fixed = fixedParts(maxHeight, LocalDensity.current.fontScale).top
    val headed = !WindowInsets.isImeVisible || maxHeight >= Layout.control * 4
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (fixed && headed) header()
        PageUnderBar(
            scroll, scroll::toTop,
            bar = {
                bar?.invoke(this)
                notice?.let { NoticeBanner(if (it.good) Tone.Success else Tone.Warning, it.words, dismiss) }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            showFor = notice,
        ) { room ->
            LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = room) {
                if (!fixed) item(key = "header") { header() }
                rows()
            }
        }
    }
}

/** What is not done from a phone, and the way to where it is. */
@Composable
internal fun OnComputer(words: String, use: KnowledgeUse) = Column(Modifier.padding(top = Space.small)) {
    ProjectHint(words)
    ComputerButton(use)
}

/** To the computer's own page. While Sovra's window there is closed it rests, and says why. */
@Composable
private fun ComputerButton(use: KnowledgeUse) {
    SButton(OPEN_ON_COMPUTER, use.computer, compact = true, variant = ButtonVariant.Ghost, enabled = use.whyNot == null, whyNot = use.whyNot)
    WhyNot(use)
}

/** Under something that rests because it needs Sovra's window on the computer. */
@Composable
internal fun WhyNot(use: KnowledgeUse) {
    use.whyNot?.let { SText(it, Modifier.padding(horizontal = Space.small), style = Type.caption, tone = TextTone.Secondary) }
}

// ---------------------------------------------------------------------------------------
// The home page, and the results in its place
// ---------------------------------------------------------------------------------------

private val GROUPS: List<HitGroup?> = listOf(null) + HitGroup.entries

@Composable
private fun KnowledgeMain(use: KnowledgeUse, state: KnowledgeState, now: Long) {
    val book = use.book
    val places = use.places
    val search = state.search
    val focus = LocalFocusManager.current
    val tabs = rememberScrollState()
    val scroll = if (search.open) places.found.list else places.home.list
    LaunchedEffect(places, search.found, search.words) {
        if (search.answered && places.foundFor != search.words) {
            places.foundFor = search.words
            places.found.list.scrollToItem(0)
        }
    }
    val lines = remember(state, use.connected) { knowledgeLines(state, use.connected) }
    val found = remember(search) { foundLines(search) }
    StayAtTop(places.home.list, joined = lines.firstOrNull() is KnowledgeLine.Failed)

    KnowledgeFrame(
        scroll,
        header = {
            ProjectHeader("Knowledge", "Back to More", use.back, main = true, working = state.reading && state.home != null || search.looking) {
                MenuButton(
                    SovraIcons.Add, "Add",
                    listOf(
                        MenuChoice(TELL_SOVRA) { use.tell() },
                        MenuChoice("A folder", use.whyNot ?: "Opens on your computer", enabled = use.whyNot == null) { use.computer() },
                    ),
                )
                MenuButton(
                    ProjectIcons.Dots, "More choices",
                    listOf(
                        MenuChoice("Refresh", enabled = use.connected) { book.refresh() },
                        MenuChoice(OPEN_ON_COMPUTER, use.whyNot ?: "The map, what has happened, search helpers", enabled = use.whyNot == null) { use.computer() },
                    ),
                )
            }
        },
        notice = state.notice, dismiss = book::dismissNotice,
        // One box for both pages: one that was made anew would lose the keyboard at the first letter.
        bar = {
            FloatingBar {
                SearchBox(
                    search.typed, { book.search(searchable(it)) }, FIND_ANYTHING, Modifier.fillMaxWidth(),
                    onSearch = { focus.clearFocus() }, says = SEARCH_EVERYTHING,
                )
                if (search.open) BarTabs(GROUPS, search.group, tabs, { it?.label ?: "Everything" }, choose = book::show)
            }
        },
    ) {
        if (search.open) items(found, key = { it.key }, contentType = { it::class }) { FoundRow(it, use, state) }
        else items(lines, key = { it.key }, contentType = { it::class }) { HomeRow(it, use, state, now) }
    }
}

@Composable
private fun HomeRow(line: KnowledgeLine, use: KnowledgeUse, state: KnowledgeState, now: Long) {
    when (line) {
        KnowledgeLine.Loading -> ProjectWaiting("Loading…")
        KnowledgeLine.NotYet -> ProjectHint(KNOWLEDGE_NOT_YET)
        is KnowledgeLine.Failed -> Retry(line.why, !use.connected || state.reading, use.book::refresh)
        is KnowledgeLine.Unsaved -> UnsavedRow(line.of, line.name, use, state)
        is KnowledgeLine.Waiting -> Noticed(line.count) { use.open(KnowledgePart.Waiting) }
        is KnowledgeLine.Title -> seeAll(line).let { all ->
            ProjectSectionTitle(line.part.heading, all, says = all?.let { "$it, ${line.part.heading}" }) { use.open(line.part) }
        }
        is KnowledgeLine.Row -> KnownRow(line.part, line.row, use, state, now)
        is KnowledgeLine.Faces -> Faces(line.people, use, state)
        is KnowledgeLine.Map -> ProjectRow(
            KnowledgePart.Links.title, linksLine(line.total) ?: "Not counted yet", SovraIcons.Link, hint = "Show the links",
        ) { use.open(KnowledgePart.Links) }
        is KnowledgeLine.PartFailed -> Retry(line.why, !use.connected || state.reading, use.book::refresh)
        is KnowledgeLine.Empty -> Column {
            ProjectHint(nothingYet(line.part))
            when (line.part) {
                KnowledgePart.AboutYou -> SButton(TELL_SOVRA, use::tell, compact = true, variant = ButtonVariant.Ghost)
                KnowledgePart.Folders, KnowledgePart.People -> ComputerButton(use)
                // They come by themselves, from the folders and the details.
                KnowledgePart.Links, KnowledgePart.Waiting -> Unit
            }
        }
    }
}

/** What somebody began and did not save: a press goes on with it. */
@Composable
private fun UnsavedRow(of: String, name: String, use: KnowledgeUse, state: KnowledgeState) = PageRow(
    name, "Not saved yet", SovraIcons.Compose, hint = "Go back to what you were writing",
    selected = of != NEW && use.places.shows(state, KnowledgeOpen.Item(KnowledgeRef(KnowledgePart.AboutYou, of))),
    endTone = TextTone.Warning,
) { use.goOn(of) }

/** One line and one button, only while something waits. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Noticed(count: Long, look: () -> Unit) = FlowRow(
    Modifier
        .fillMaxWidth()
        .padding(vertical = Space.small)
        .clip(RoundedCornerShape(Radius.field))
        .background(LocalPalette.current.surfaceContainerLow)
        .padding(start = Space.medium, end = Space.compact, top = Space.compact, bottom = Space.compact),
    horizontalArrangement = Arrangement.SpaceBetween,
    itemVerticalAlignment = Alignment.CenterVertically,
) {
    SText(noticed(count), Modifier.padding(end = Space.small, top = Space.snug, bottom = Space.snug))
    SButton("Have a look", look, compact = true, hint = "Show what waits for your yes or no")
}

// ---- Rows that stand on the home page and in the lists ----

@Composable
private fun KnownRow(part: KnowledgePart, row: KnowledgeRow, use: KnowledgeUse, state: KnowledgeState, now: Long) {
    val item = opens(part, row)
    val selected = use.places.shows(state, item)
    val open = { use.places.choose(item) }
    when (row) {
        is SavedDetail -> ProjectRow(
            row.text, detailLine(row, now), if (row.from != null) SovraIcons.Chat else ProjectIcons.Note,
            selected, hint = "Open this detail", nameLines = 2, onClick = open,
        )
        is KnownFolder -> ProjectRow(
            row.name, row.words, SovraIcons.Folder, selected, hint = "Open this folder",
            subtitleTone = if (row.needsYou) TextTone.Warning else TextTone.Secondary, onClick = open,
        )
        is KnownPerson -> PersonRow(row, selected, open)
        // These two are read where they stand.
        is KnownLink -> LinkRow(row)
        is WaitingDetail -> WaitingRow(row, use, state)
    }
}

@Composable
internal fun PersonRow(person: KnownPerson, selected: Boolean = false, open: () -> Unit) =
    ProjectRow(person.name, waysLine(person.ways), selected, hint = "Open this person", onClick = open) { Face(person, Layout.compactControl) }

/** Somebody's initials on a colour of their own. Only seen: the name stands beside it. */
@Composable
internal fun Face(person: KnownPerson, size: Dp) {
    val tones = LocalPalette.current.tiles
    val tone = tones[toneOf(person.id, tones.size)]
    Box(
        Modifier.size(size).clip(CircleShape).background(tone.fill).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        // As large as the circle, whatever the size of the text: letters that grew would leave it.
        val letters = with(LocalDensity.current) { (size * 0.36f).toSp() }
        SText(initialsOf(person), style = Type.label.copy(color = tone.ink, fontSize = letters, lineHeight = letters, fontWeight = FontWeight.Medium), maxLines = 1)
    }
}

/** Up to six people beside each other. With very large text their names need the whole line. */
@Composable
private fun Faces(people: List<KnownPerson>, use: KnowledgeUse, state: KnowledgeState) {
    val scale = LocalDensity.current.fontScale
    val open = { person: KnownPerson -> use.places.choose(opens(KnowledgePart.People, person)) }
    val shown = { person: KnownPerson -> use.places.shows(state, opens(KnowledgePart.People, person)) }
    if (scale >= 1.5f) Column { people.forEach { PersonRow(it, shown(it)) { open(it) } } }
    else BoxWithConstraints(Modifier.fillMaxWidth()) {
        val beside = facesBeside(people.size, (maxWidth / (76.dp * scale.coerceAtLeast(1f))).toInt())
        val each = (maxWidth / beside).coerceAtMost(104.dp)
        Column {
            people.chunked(beside).forEach { row ->
                Row {
                    row.forEach { person ->
                        val chosen = shown(person)
                        Column(
                            Modifier
                                .width(each)
                                .clip(RoundedCornerShape(Radius.control))
                                .then(if (chosen) Modifier.background(LocalPalette.current.selection).semantics { this.selected = true } else Modifier)
                                .clickable(role = Role.Button, onClickLabel = "Open this person") { open(person) }
                                .padding(Space.small),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Space.snug),
                        ) {
                            Face(person, FACE)
                            SText(person.name, style = Type.caption.copy(textAlign = TextAlign.Center), maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkRow(link: KnownLink) = Column(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = Space.small, vertical = Space.snug),
    verticalArrangement = Arrangement.spacedBy(Space.hair),
) {
    SText("${link.from} ${link.words} ${link.to}")
    if (link.where.isNotBlank()) SText(link.where, style = Type.caption, tone = TextTone.Secondary)
}

/** A sentence Sovra noticed, where it read it, and the two answers. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaitingRow(row: WaitingDetail, use: KnowledgeUse, state: KnowledgeState) {
    var whole by rememberSaveable(row.id) { mutableStateOf(false) }
    var longer by remember(row.id) { mutableStateOf(false) }
    val deciding = KnowledgeChange.Decide(row.id, yes = true).about in state.doing
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = Space.compact)
            .clip(RoundedCornerShape(Radius.card))
            .background(LocalPalette.current.surfaceContainerLow)
            .padding(Space.medium),
        verticalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        SText(row.sentence, style = Type.body.copy(fontWeight = FontWeight.Medium))
        if (row.where.isNotBlank()) SText("From ${row.where}", style = Type.caption, tone = TextTone.Secondary)
        if (row.wording.isNotBlank()) {
            SText("“${row.wording}”", style = Type.caption, tone = TextTone.Secondary, maxLines = if (whole) Int.MAX_VALUE else 3, onCut = { longer = true })
            if (longer || whole) SButton(
                if (whole) "Show less" else "Show all of it", { whole = !whole }, compact = true, variant = ButtonVariant.Ghost,
                says = if (whole) "Show less of where this was read" else "Show all of where this was read",
            )
        }
        if (deciding) ProjectWaiting("Saving your answer…")
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            SButton("Yes, save it", { use.book.change(KnowledgeChange.Decide(row.id, yes = true)) }, enabled = use.connected, whyNot = NOT_REACHED, says = "Yes, save: ${row.sentence}")
            SButton("No", { use.book.change(KnowledgeChange.Decide(row.id, yes = false)) }, enabled = use.connected, whyNot = NOT_REACHED, says = "No, leave out: ${row.sentence}")
        }
    }
}

// ---- Results ----

@Composable
private fun FoundRow(line: FoundLine, use: KnowledgeUse, state: KnowledgeState) {
    when (line) {
        is FoundLine.Count -> SText(
            resultsLine(line.count), Modifier.padding(horizontal = Space.small).semantics { liveRegion = LiveRegionMode.Polite },
            style = Type.caption, tone = TextTone.Secondary,
        )
        is FoundLine.Title -> line.all.let { group ->
            ProjectSectionTitle(line.words, group?.let { "See all ${line.count}" }, says = "See all ${line.count}, ${line.words}") { use.book.show(group) }
        }
        is FoundLine.Hit -> HitRow(line.hit, use, state)
        is FoundLine.NoMatch -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            ProjectHint(noMatch(line.words, line.group))
            if (line.group != null) SButton("Show everything", { use.book.show(null) }, compact = true, variant = ButtonVariant.Ghost)
        }
        FoundLine.Looking -> ProjectWaiting("Looking…")
        is FoundLine.Failed -> Retry(line.why, !use.connected || state.search.looking, use.book::searchAgain)
        is FoundLine.Told -> ProjectHint(line.words)
    }
}

@Composable
private fun HitRow(hit: KnowledgeHit, use: KnowledgeUse, state: KnowledgeState) {
    val leads = opens(hit)
    val selected = use.places.front.let { it == leads || leads is KnowledgeOpen.Item && use.places.shows(state, leads) }
    ProjectRow(
        hit.title, hitLine(hit), hitIcon(hit.group), selected, hint = "Open this result", nameLines = 2, subtitleLines = 3,
    ) { use.places.choose(leads) }
}

internal fun hitIcon(group: HitGroup) = when (group) {
    HitGroup.AboutYou -> ProjectIcons.Note
    HitGroup.Files -> SovraIcons.Document
    HitGroup.People -> SovraIcons.Person
    HitGroup.Projects -> SovraIcons.Folder
    HitGroup.SavedWork -> SovraIcons.Book
}

// ---------------------------------------------------------------------------------------
// A part with all that is in it
// ---------------------------------------------------------------------------------------

@Composable
private fun KnowledgePartPage(use: KnowledgeUse, state: KnowledgeState, part: KnowledgePart, now: Long) {
    val book = use.book
    val list = state.list(part)
    val scroll = use.places.list.list
    val focus = LocalFocusManager.current
    // Once it was offered it stays: fewer rows, or none, are what it is for.
    var searched by remember(part) { mutableStateOf(false) }
    val searches = searched || searchesList(list)
    LaunchedEffect(part, searches) { if (searches) searched = true }
    LaunchedEffect(use.places, scroll, list.asked) {
        val asked = list.asked ?: return@LaunchedEffect
        val other = use.places.listedFor.let { it != null && it != asked }
        use.places.listedFor = asked
        if (other) scroll.scrollToItem(0)
    }
    // The box to write in is at the top, and may have been scrolled out of sight.
    LaunchedEffect(use.places, scroll) { snapshotFlow { use.places.writes }.collect { if (it) scroll.scrollToItem(0) } }
    val whole = list.words.isEmpty()

    KnowledgeFrame(
        scroll,
        header = {
            ProjectHeader(part.title, "Back to Knowledge", use.places::toHome, main = true, working = list.reading && list.read) {
                MenuButton(
                    ProjectIcons.Dots, "More choices",
                    listOfNotNull(
                        MenuChoice("Refresh", enabled = use.connected) {
                            book.readAgain(part)
                            book.glance()
                        },
                        if (part == KnowledgePart.AboutYou) MenuChoice(
                            "Also show what was corrected or removed", enabled = use.connected, chosen = list.past,
                        ) { book.showPast(!list.past) } else null,
                        MenuChoice(OPEN_ON_COMPUTER, use.whyNot ?: doneThere(part), enabled = use.whyNot == null) { use.computer() },
                    ),
                )
            }
        },
        notice = state.notice, dismiss = book::dismissNotice,
        bar = if (!searches) null else ({
            FloatingBar {
                SearchBox(
                    list.typed, { book.find(part, searchable(it)) }, searchIn(part), Modifier.fillMaxWidth(), onSearch = { focus.clearFocus() },
                )
            }
        }),
    ) {
        if (part == KnowledgePart.AboutYou && whole) {
            item(key = "tell") { TellSovra(use, state) }
            state.home?.remembering?.let { item(key = "switch") { RememberingSwitch(use, state) } }
            item(key = "saved") { ProjectSectionTitle("Everything saved about you") }
            items(state.unsaved.filter { it.key != NEW }, key = { "unsaved-${it.key}" }) { UnsavedRow(it.key, nameOf(it.value), use, state) }
        }
        if (part == KnowledgePart.Waiting && list.items.isNotEmpty()) item(key = "says") { ProjectHint(YES_OR_NO) }
        list.problem?.let { item(key = "problem") { Retry(it, !use.connected || list.reading) { book.readAgain(part) } } }
        items(list.items, key = { "row-${it.id}" }, contentType = { it::class }) { KnownRow(part, it, use, state, now) }
        nothingIn(part, list)?.let {
            item(key = "none") { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { ProjectHint(it) } }
        }
        if (list.items.isEmpty() && list.reading) item(key = "loading") { ProjectWaiting(if (whole) "Loading…" else "Looking…") }
        when {
            list.readingMore -> item(key = "more") { ProjectWaiting("Loading…") }
            list.moreProblem != null -> item(key = "more") { Retry(list.moreProblem, !use.connected) { book.more(part) } }
            list.next != null && list.asked == list.words -> item(key = "more") {
                SButton("Show more", { book.more(part) }, Modifier.fillMaxWidth(), enabled = use.connected && !list.reading)
            }
        }
        if (whole && list.read) onlyThere(part)?.let { item(key = "computer") { OnComputer(it, use) } }
    }
}

/** The box for something new, on the page of what is saved about the person. */
@Composable
private fun TellSovra(use: KnowledgeUse, state: KnowledgeState) {
    val asked = remember { FocusRequester() }
    LaunchedEffect(use.places) {
        snapshotFlow { use.places.writes }.collect { writes ->
            if (!writes) return@collect
            runCatching { asked.requestFocus() }
            use.places.writes = false
        }
    }
    KnowledgeWriting(NEW, state.writing[NEW] ?: UnsavedWords(), use, TELL_OR_CORRECT, Modifier.focusRequester(asked))
}

@Composable
private fun RememberingSwitch(use: KnowledgeUse, state: KnowledgeState) {
    val now = state.home?.remembering ?: return
    Column(Modifier.padding(horizontal = Space.small, vertical = Space.small)) {
        SwitchRow(REMEMBER_SWITCH, state.switching ?: now.on, enabled = use.connected && now.canChange && state.switching == null) {
            use.book.change(KnowledgeChange.SetRemembering(it))
        }
        SText(listOf(now.words.trim(), REMEMBER_WHERE).filter(String::isNotEmpty).joinToString(" "), style = Type.caption, tone = TextTone.Secondary)
    }
}
