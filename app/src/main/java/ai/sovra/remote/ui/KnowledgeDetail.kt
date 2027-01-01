/*
 * One thing out of Knowledge, opened: a saved detail with its words, where they come from and
 * what it said before; a folder; a person; a result; saved work. And the box that words for
 * Knowledge are written in, which says at every moment what became of them.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.KnowledgeState
import ai.sovra.remote.data.NEW
import ai.sovra.remote.data.OpenedItem
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Sent
import ai.sovra.remote.data.Standing
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.UnsavedWords
import ai.sovra.remote.data.about
import ai.sovra.remote.protocol.HitGroup
import ai.sovra.remote.protocol.HitTarget
import ai.sovra.remote.protocol.KnowledgeChange
import ai.sovra.remote.protocol.KnowledgeHit
import ai.sovra.remote.protocol.KnowledgePart
import ai.sovra.remote.protocol.KnowledgeRef
import ai.sovra.remote.protocol.KnownFolder
import ai.sovra.remote.protocol.KnownPerson
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.LibraryQuery
import ai.sovra.remote.protocol.OpenDetail
import ai.sovra.remote.protocol.OpenFolder
import ai.sovra.remote.protocol.OpenPerson
import ai.sovra.remote.protocol.SavedDetail
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** What is open, over its list or beside it ([split]). */
@Composable
internal fun KnowledgeFront(store: RemoteStore, use: KnowledgeUse, state: KnowledgeState, front: KnowledgeOpen, split: Boolean, now: Long) {
    val header: @Composable (String) -> Unit = { title ->
        ProjectHeader(
            title, if (split) "Close details" else use.places.backFromItem(state.search.open), use.places::close,
            backIcon = if (split) SovraIcons.Close else SovraIcons.Back,
        )
    }
    key(front) {
        when (front) {
            is KnowledgeOpen.Item -> KnowledgeThing(use, state, front, split, now, header)
            is KnowledgeOpen.Result -> KnowledgeResult(use, front.hit, header)
            is KnowledgeOpen.Work -> WorkReader(
                store, SelectedWork(front.item, LibraryQuery()), projects = emptyList(), disabled = !use.connected,
                close = use.places::close, changed = {}, embedded = split,
                savedOffsets = use.places.readerOffsets, onOffsetsChange = { use.places.readerOffsets = it },
                backLabel = "Back to the result",
            )
        }
    }
}

// ---------------------------------------------------------------------------------------
// A detail, a folder, a person
// ---------------------------------------------------------------------------------------

@Composable
private fun KnowledgeThing(
    use: KnowledgeUse, state: KnowledgeState, asked: KnowledgeOpen.Item, split: Boolean, now: Long, header: @Composable (String) -> Unit,
) {
    // A correction gives a detail another name. Whoever had it open goes on with the new version.
    val ref = state.shown(asked)
    LaunchedEffect(asked) { use.book.open(use.book.state.value.shown(asked)) }
    val opened = state.opened[ref] ?: OpenedItem()
    val row = state.rowOf(ref)
    val writing = if (ref.part == KnowledgePart.AboutYou) state.correction(ref.id) else null

    KnowledgeFrame(
        rememberLazyListState(),
        header = {
            header(
                when (row) {
                    is KnownFolder -> row.name
                    is KnownPerson -> row.name
                    else -> if (ref.part == KnowledgePart.AboutYou) "Saved detail" else ref.part.title
                },
            )
        },
        // Beside the list the list says it.
        notice = state.notice.takeIf { !split }, dismiss = use.book::dismissNotice,
    ) {
        opened.problem?.let { item(key = "problem") { Retry(it, !use.connected || opened.reading) { use.book.open(ref) } } }
        when (row) {
            is SavedDetail -> detailLines(row, opened.item as? OpenDetail, writing, use, state, now)
            is KnownFolder -> folderLines(row, opened.item as? OpenFolder, use, state, now)
            is KnownPerson -> personLines(row, opened.item as? OpenPerson, use)
            // Words for a detail that is not known yet, or no longer: they are never out of reach.
            else -> writing?.let { (key, words) -> item(key = "writing") { Correction(key, words, use) } }
        }
        if (opened.item == null && opened.problem == null) item(key = "loading") { ProjectWaiting("Loading…") }
    }
}

private fun LazyListScope.detailLines(
    row: SavedDetail, item: OpenDetail?, writing: Map.Entry<String, UnsavedWords>?, use: KnowledgeUse, state: KnowledgeState, now: Long,
) {
    item(key = "words") {
        Column(Modifier.padding(horizontal = Space.small, vertical = Space.small), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
            if (writing?.value?.compares == true) SText(SAYS_NOW, style = Type.caption, tone = TextTone.Secondary)
            SelectionContainer { SText(row.text, style = Type.sectionTitle) }
            SText(detailLine(row, now), style = Type.caption, tone = TextTone.Secondary)
        }
    }
    when {
        writing != null -> item(key = "writing") { Correction(writing.key, writing.value, use) }
        item != null && item.canChange -> item(key = "change") { ChangeDetail(row, use, state) }
        item != null -> fixedFor(item)?.let { item(key = "fixed") { ProjectHint(it) } }
    }
    // Whoever is correcting it is led there by the words they wrote.
    if (writing == null) item?.now?.let { id ->
        item(key = "now") {
            Box(Modifier.padding(horizontal = Space.small, vertical = Space.small)) {
                SButton("See what it says now", { use.places.further(KnowledgeOpen.Item(KnowledgeRef(KnowledgePart.AboutYou, id))) })
            }
        }
    }
    if (item == null) return
    val source = sourceOf(item)
    if (source != null || item.chat != null) {
        item(key = "from") { ProjectSectionTitle("Where this comes from") }
        if (source != null) {
            item(key = "source") { Dated("“${source.words}”", dayWords(source.saved, now), TextTone.Primary) }
        }
        item.chat?.let { chat ->
            item(key = "chat") {
                PageRow(chat.title, "Open the chat", SovraIcons.Chat, enabled = use.connected, endTone = TextTone.Link, hint = "Open this chat") {
                    use.chat(chat.title)
                }
            }
        }
    }
    if (item.earlier.isNotEmpty()) {
        item(key = "before") { ProjectSectionTitle("What it said before") }
        items(item.earlier, key = { "before-${it.id}" }) { Dated(it.text, dayWords(it.saved, now), TextTone.Secondary) }
    }
}

/** Words to read, and the day they are from. */
@Composable
private fun Dated(words: String, day: String?, tone: TextTone) = Column(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = Space.small, vertical = Space.snug),
    verticalArrangement = Arrangement.spacedBy(Space.hair),
) {
    SelectionContainer { SText(words, tone = tone) }
    if (day != null) SText(day, style = Type.caption, tone = TextTone.Secondary)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChangeDetail(row: SavedDetail, use: KnowledgeUse, state: KnowledgeState) {
    var asks by rememberSaveable { mutableStateOf(false) }
    val remove = KnowledgeChange.Remove(row.id)
    if (remove.about in state.doing) {
        ProjectWaiting("Removing…")
        return
    }
    FlowRow(
        Modifier.padding(horizontal = Space.small, vertical = Space.small),
        horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SButton("Correct", { use.book.correct(row) }, hint = "Change what it says")
        SButton("Remove", { asks = true }, variant = ButtonVariant.Ghost, enabled = use.connected, hint = "Asks first", whyNot = NOT_REACHED)
    }
    if (asks) ProjectQuestionDialog("Remove this detail?", "“${row.text}”\n\n$REMOVE_SAYS", dismiss = { asks = false }) {
        SButton("Keep it", { asks = false })
        SButton(
            "Remove",
            {
                asks = false
                use.book.change(remove)
            },
            variant = ButtonVariant.Danger, enabled = use.connected, whyNot = NOT_REACHED,
        )
    }
}

@Composable
private fun Correction(key: String, words: UnsavedWords, use: KnowledgeUse) =
    KnowledgeWriting(key, words, use, label = "What this should say")

private fun LazyListScope.folderLines(row: KnownFolder, item: OpenFolder?, use: KnowledgeUse, state: KnowledgeState, now: Long) {
    item(key = "state") {
        Column(Modifier.padding(horizontal = Space.small, vertical = Space.small), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
            SText(row.words, style = Type.sectionTitle, tone = if (row.needsYou) TextTone.Warning else TextTone.Primary)
            item?.lastRead?.let { dayWords(it, now) }?.let { SText("Last read: $it", tone = TextTone.Secondary) }
            SText(
                if (row.keepsUp) "Sovra reads what changes in it by itself." else "Sovra reads it again only when you ask.",
                tone = TextTone.Secondary,
            )
            SelectionContainer { SText(row.place, style = Type.caption, tone = TextTone.Secondary) }
        }
    }
    item(key = "read") {
        val change = if (row.beingRead) KnowledgeChange.StopReading(row.id) else KnowledgeChange.ReadAgain(row.id)
        Column(Modifier.padding(horizontal = Space.small, vertical = Space.small), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
            SButton(
                if (row.beingRead) "Stop reading" else "Read again", { use.book.change(change) },
                enabled = use.connected && change.about !in state.doing, whyNot = if (use.connected) "Waiting for your computer" else NOT_REACHED,
            )
            SText(
                if (row.beingRead) STOPS_READING else "Your files stay as they are. Sovra only reads them.",
                style = Type.caption, tone = TextTone.Secondary,
            )
        }
    }
    if (item != null && item.problems.isNotEmpty()) {
        item(key = "problems") { ProjectSectionTitle("What could not be read") }
        items(item.problems.take(MOST_PROBLEMS)) { ProjectHint(it) }
        if (item.problems.size > MOST_PROBLEMS) item(key = "more-problems") { ProjectHint("And ${item.problems.size - MOST_PROBLEMS} more.") }
    }
    item(key = "computer") { OnComputer("To remove it, or to change what is read, use your computer.", use) }
}

private const val MOST_PROBLEMS = 20

private fun LazyListScope.personLines(row: KnownPerson, item: OpenPerson?, use: KnowledgeUse) {
    item(key = "person") {
        Row(
            Modifier.fillMaxWidth().padding(Space.small),
            horizontalArrangement = Arrangement.spacedBy(Space.medium), verticalAlignment = Alignment.CenterVertically,
        ) {
            Face(row, 64.dp)
            SText(waysLine(row.ways) ?: "Sovra knows no way to reach them yet.", Modifier.weight(1f), tone = TextTone.Secondary)
        }
    }
    if (row.ways.isNotEmpty()) {
        item(key = "ways") { ProjectSectionTitle("How to reach them") }
        items(row.ways) { way ->
            Column(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = Space.small, vertical = Space.snug),
                verticalArrangement = Arrangement.spacedBy(Space.hair),
            ) {
                SText(wayWord(way.kind).replaceFirstChar(Char::uppercase), style = Type.caption, tone = TextTone.Secondary)
                SelectionContainer { SText(way.label) }
            }
        }
    }
    val same = item?.maybeSame.orEmpty()
    if (same.isNotEmpty()) {
        item(key = "same") { ProjectSectionTitle("Maybe the same person") }
        items(same, key = { "same-${it.id}" }) { other ->
            PersonRow(other) { use.places.further(KnowledgeOpen.Item(KnowledgeRef(KnowledgePart.People, other.id))) }
        }
    }
    item(key = "computer") {
        OnComputer(if (same.isEmpty()) "To write to them, use your computer." else "Join them, or write to them, on your computer.", use)
    }
}

// ---------------------------------------------------------------------------------------
// A result without a page of its own here
// ---------------------------------------------------------------------------------------

@Composable
private fun KnowledgeResult(use: KnowledgeUse, hit: KnowledgeHit, header: @Composable (String) -> Unit) = KnowledgeFrame(
    rememberLazyListState(), header = { header(hit.group.label) }, notice = null, dismiss = {},
) {
    item(key = "words") {
        Column(Modifier.padding(horizontal = Space.small, vertical = Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.snug)) {
                SText(hit.title, style = Type.sectionTitle)
                if (hit.where.isNotBlank()) SText(hit.where, style = Type.caption, tone = TextTone.Secondary)
            }
            if (hit.words.isNotBlank()) SelectionContainer { SText("“${hit.words.trim()}”") }
        }
    }
    if (hit.open != null) item(key = "leads") {
        Box(Modifier.padding(horizontal = Space.small)) {
            when (val open = hit.open) {
                is KnowledgeRef -> SButton("Show the folder", { use.places.further(KnowledgeOpen.Item(open)) })
                is HitTarget.Project -> SButton(
                    "Open this project", { use.project(LibraryProject(open.id, hit.title, 1L)) }, enabled = use.connected, whyNot = NOT_REACHED,
                )
                is HitTarget.SavedWork -> workOf(hit)?.let { work -> SButton("Read it here", { use.places.further(KnowledgeOpen.Work(work)) }) }
            }
        }
    }
    if (hit.group == HitGroup.Files) item(key = "computer") { OnComputer("The file itself opens on your computer.", use) }
}

// ---------------------------------------------------------------------------------------
// Writing
// ---------------------------------------------------------------------------------------

/**
 * The box for a new detail ([NEW]) or for what one should say, with what became of the words.
 * They stay in it through a failure, a turned phone and the app closing. Words whose answer was
 * lost are sent again only by the person.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KnowledgeWriting(key: String, words: UnsavedWords, use: KnowledgeUse, label: String, modifier: Modifier = Modifier) {
    val book = use.book
    val new = key == NEW
    var asks by rememberSaveable(key) { mutableStateOf(false) }
    val note = noteOn(words)
    Column(Modifier.padding(horizontal = Space.small, vertical = Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        WritingBox(
            words.text, { book.write(key, it) }, placeholder = label, label = label, modifier,
            enabled = !words.still, minLines = if (new) 1 else 2, maxLines = 8,
        )
        when (note) {
            null -> Unit
            is WordsNote.Busy -> ProjectWaiting(note.says)
            is WordsNote.Problem -> ProjectNote(Tone.Danger, note.says)
            else -> ProjectNote(Tone.Warning, note.says)
        }
        if (note !is WordsNote.Busy && (!new || words.text.isNotEmpty())) FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            val main: @Composable (String, Boolean, () -> Unit) -> Unit = { name, can, act ->
                SButton(name, act, variant = ButtonVariant.Primary, enabled = can && use.connected, whyNot = NOT_REACHED.takeIf { !use.connected })
            }
            when {
                words.sent == Sent.Unsure -> main("Look again", true) { book.check(key) }
                words.sent == Sent.NotThere -> main("Send it again", words.canSave) { book.save(key) }
                words.standing == Standing.Changed -> main("Read it again", true) { book.readBefore(key) }
                words.standing == Standing.Gone -> main("Save as something new", words.canSave) { book.save(key) }
                else -> main(if (new) "Save" else "Save correction", words.canSave) { book.save(key) }
            }
            SButton("Cancel", { if (words.unsaved) asks = true else book.cancel(key) }, variant = ButtonVariant.Ghost)
        }
        if (!use.connected && words.unsaved && note !is WordsNote.Busy) SText(KEPT_HERE, style = Type.caption, tone = TextTone.Secondary)
    }
    if (asks) ProjectQuestionDialog("Discard what you wrote?", MAY_BE_SAVED.takeIf { words.sent == Sent.Unsure }, dismiss = { asks = false }) {
        SButton("Keep writing", { asks = false })
        SButton(
            "Discard",
            {
                asks = false
                book.cancel(key)
            },
            variant = ButtonVariant.Danger,
        )
    }
}
