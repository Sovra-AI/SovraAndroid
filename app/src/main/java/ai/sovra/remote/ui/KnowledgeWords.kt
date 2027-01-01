/*
 * What the Knowledge pages show and say, worked out without drawing anything: the lines of the
 * home page and of the results in their order, where the person is and where Back leads, and the
 * sentences that the iPhone app says in the same words.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.KnowledgeList
import ai.sovra.remote.data.KnowledgeSearch
import ai.sovra.remote.data.KnowledgeState
import ai.sovra.remote.data.NEW
import ai.sovra.remote.data.NOT_READ_AGAIN
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Sent
import ai.sovra.remote.data.Standing
import ai.sovra.remote.data.SavedAsNew
import ai.sovra.remote.data.UnsavedWords
import ai.sovra.remote.data.peek
import ai.sovra.remote.data.sameWords
import ai.sovra.remote.protocol.DetailSource
import ai.sovra.remote.protocol.HitGroup
import ai.sovra.remote.protocol.HitTarget
import ai.sovra.remote.protocol.KnowledgeHit
import ai.sovra.remote.protocol.KnowledgePart
import ai.sovra.remote.protocol.KnowledgePeek
import ai.sovra.remote.protocol.KnowledgeRef
import ai.sovra.remote.protocol.KnowledgeRow
import ai.sovra.remote.protocol.KnownPerson
import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.LibraryKind
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.MAX_KNOWLEDGE_QUERY
import ai.sovra.remote.protocol.OpenDetail
import ai.sovra.remote.protocol.SavedDetail
import ai.sovra.remote.protocol.Way
import ai.sovra.remote.protocol.detailProblem
import ai.sovra.remote.protocol.onlySaid
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.WeakHashMap

// ---------------------------------------------------------------------------------------
// Words
// ---------------------------------------------------------------------------------------

internal const val FIND_ANYTHING = "Find anything…"
internal const val SEARCH_EVERYTHING = "Search everything Sovra knows"
internal const val TELL_SOVRA = "Tell Sovra something"
internal const val TELL_OR_CORRECT = "Tell Sovra something, or correct it"
internal const val REMEMBER_SWITCH = "Remember things from my chats"
internal const val REMEMBER_WHERE = "Saved on your computer. The AI you chose reads your messages to learn from them."
internal const val YES_OR_NO = "Yes saves it. No leaves it out. The files and chats stay as they are."
internal const val REMOVE_SAYS = "Sovra stops using it. The words and the chat it came from stay on your computer."
internal const val STOPS_READING = "What was read so far stays. After that, Sovra reads it again only when you ask."
internal const val SAYS_NOW = "On your computer it says this now:"
internal const val WINDOW_NEEDED = "Sovra’s window is closed on your computer. Open it there first."
internal const val STILL_BUSY = "Your computer is still busy with the last thing you asked. Try again in a moment."
internal const val NOT_REACHED = "Your computer can’t be reached just now."
internal const val KEPT_HERE = "Your computer can’t be reached just now. What you wrote is kept on this phone."
internal const val KNOWLEDGE_AWAY = "This is how it was when Sovra last looked. What you write is kept on this phone."
internal const val KNOWLEDGE_NOT_YET = "What Sovra knows shows here once your computer is connected."
internal const val MAY_BE_SAVED = "Your computer did not confirm it, so it may have been saved there."

/**
 * Why nothing that is shown in Sovra's own window can be opened now. Null while it can.
 *
 * @param connected the computer answers, also while its window is closed.
 */
internal fun whyNotThere(connected: Boolean, windowClosed: Boolean): String? = when {
    windowClosed -> WINDOW_NEEDED
    !connected -> NOT_REACHED
    else -> null
}

/** The page of a part. The home page calls the links by the name of their page on the computer. */
internal val KnowledgePart.title: String get() = when (this) {
    KnowledgePart.AboutYou -> "About you"
    KnowledgePart.Folders -> "Folders"
    KnowledgePart.People -> "People"
    KnowledgePart.Links -> "How things connect"
    KnowledgePart.Waiting -> "Waiting for you"
}

internal val KnowledgePart.heading: String get() = if (this == KnowledgePart.Links) "Map" else title

internal val HitGroup.label: String get() = when (this) {
    HitGroup.AboutYou -> "About you"
    HitGroup.Files -> "Files"
    HitGroup.People -> "People"
    HitGroup.Projects -> "Projects"
    HitGroup.SavedWork -> "Saved work"
}

/** Nothing is in this part at all. Never said of a search that found nothing. */
internal fun nothingYet(part: KnowledgePart): String = when (part) {
    KnowledgePart.AboutYou -> "Nothing saved about you yet."
    KnowledgePart.Folders -> "Sovra reads no folders yet. Choose one on your computer, and you can find what is in it from here."
    KnowledgePart.People -> "Nobody here yet. People come from the apps and files you connect on your computer."
    KnowledgePart.Links -> "No links yet. They come from what Sovra reads and remembers."
    KnowledgePart.Waiting -> "Nothing is waiting. When Sovra notices something worth keeping, it asks you here."
}

internal fun noMatch(words: String, group: HitGroup? = null): String =
    if (group == null) "No match for “$words”. Try another word, or fewer of them."
    else "No match for “$words” in ${group.label}."

/** "1 link", "41 links". Null when the computer does not know how many. */
internal fun linksLine(total: Long?): String? = total?.let { if (it == 1L) "1 link" else "$it links" }

internal fun noticed(waiting: Long): String = if (waiting == 1L) "1 thing Sovra noticed" else "$waiting things Sovra noticed"

internal fun resultsLine(count: Int): String = if (count == 1) "1 result" else "$count results"

/** Where a detail is from, and the day it was saved. */
internal fun detailLine(detail: SavedDetail, nowMs: Long): String =
    listOfNotNull("No longer used".takeIf { !detail.current }, detail.from, dayWords(detail.saved, nowMs)).joinToString(" · ")

/** The ways to reach somebody, each once: "WhatsApp, email". */
internal fun waysLine(ways: List<Way>): String? =
    ways.map { wayWord(it.kind) }.distinct().joinToString(", ").replaceFirstChar(Char::uppercase).takeIf(String::isNotEmpty)

internal fun wayWord(kind: String): String = when (kind) {
    "whatsapp" -> "WhatsApp"
    "phone" -> "phone"
    "telegram" -> "Telegram"
    "email" -> "email"
    // One that a newer computer knows, in its own word.
    else -> kind.replace('_', ' ')
}

/** What the page of an opened thing is called, until its own name is read. */
internal fun openedTitle(ref: KnowledgeRef): String = when {
    ref.part != KnowledgePart.AboutYou -> ref.part.title
    onlySaid(ref.id) -> "You said"
    else -> "Saved detail"
}

/** Why there is nothing to correct or remove. Null where there is. */
internal fun fixedFor(item: OpenDetail): String? = when {
    item.now != null -> "This was corrected since. It is kept so that you can see what it said."
    item.canChange -> null
    item.row.current -> "You said this in a chat. It is not a saved detail, so there is nothing to correct or remove here."
    item.row.onlySaid -> "You said this in a chat. What Sovra learned from it was corrected or removed since."
    else -> "This was corrected or removed. It is kept so that you can see what it said."
}

/** The words a detail comes from, where they say more than the detail does. */
internal fun sourceOf(item: OpenDetail): DetailSource? = item.source?.takeIf { it.words.isNotBlank() && !sameWords(it.words, item.row.text) }

/** A result under its title: where it is, and the wording that fits what was looked for. */
internal fun hitLine(hit: KnowledgeHit): String =
    listOf(hit.where.trim(), hit.words.trim().takeIf { it.isNotEmpty() && !it.equals(hit.title.trim(), ignoreCase = true) }?.let { "“$it”" }.orEmpty())
        .filter(String::isNotEmpty).joinToString("\n")

internal fun searchIn(part: KnowledgePart): String = when (part) {
    KnowledgePart.AboutYou -> "Search what is saved about you"
    KnowledgePart.Folders -> "Search your folders"
    KnowledgePart.People -> "Search people"
    KnowledgePart.Links -> "Search how things connect"
    KnowledgePart.Waiting -> "Search what waits"
}

/** What is only done on the computer, said under the whole list. Null where a phone can do all of it. */
internal fun onlyThere(part: KnowledgePart): String? = when (part) {
    KnowledgePart.AboutYou, KnowledgePart.Waiting -> null
    KnowledgePart.Folders -> "Folders are added and removed on your computer."
    KnowledgePart.People -> "Write to somebody, or join two entries of one person, on your computer."
    KnowledgePart.Links -> "The drawn map is on your computer."
}

/** The same for the menu, in a few words. */
internal fun doneThere(part: KnowledgePart): String = when (part) {
    KnowledgePart.AboutYou -> "How remembering works, what has happened, training"
    KnowledgePart.Folders -> "Add or remove a folder, search helpers"
    KnowledgePart.People -> "Write to somebody, join two entries"
    KnowledgePart.Links -> "The drawn map"
    KnowledgePart.Waiting -> "Everything there is to this page"
}

/** At most two letters for the circle, when the computer sends none. */
internal fun initialsOf(person: KnownPerson): String = person.initials.ifBlank {
    person.name.split(' ').filter(String::isNotBlank).take(2).joinToString("") { it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase()
}

/** The same colour for the same person, wherever the circle stands. The last tone is the neutral one and stays free. */
internal fun toneOf(id: String, tones: Int): Int = Math.floorMod(id.hashCode(), tones - 1)

/** As many faces beside each other as fit, in rows that are about equally long. */
internal fun facesBeside(people: Int, fit: Int): Int {
    val rows = (people + fit.coerceAtLeast(1) - 1) / fit.coerceAtLeast(1)
    return if (rows == 0) 1 else (people + rows - 1) / rows
}

/** What a search box takes: one line, and no more than the computer looks for. */
internal fun searchable(typed: String): String {
    val line = typed.map { if (it.isISOControl()) ' ' else it }.joinToString("")
    return if (line.codePointCount(0, line.length) <= MAX_KNOWLEDGE_QUERY) line else line.substring(0, line.offsetByCodePoints(0, MAX_KNOWLEDGE_QUERY))
}

/** As much as is known of a thing before the computer has answered about it. */
internal fun KnowledgeState.rowOf(ref: KnowledgeRef): KnowledgeRow? {
    opened[ref]?.item?.let { return it.row }
    return (list(ref.part).items + home?.peek(ref.part)?.items.orEmpty()).firstOrNull { it.id == ref.id }
}

/** What is said about words that were sent, or that no longer fit what they correct. */
internal sealed interface WordsNote {
    val says: String

    /** Something is on its way. */
    data class Busy(override val says: String) : WordsNote
    data class Problem(override val says: String) : WordsNote
    data class LookUp(override val says: String) : WordsNote
    data class SendAgain(override val says: String) : WordsNote
    data class ReadAgain(override val says: String) : WordsNote
    data class Gone(override val says: String) : WordsNote
}

internal fun noteOn(words: UnsavedWords): WordsNote? = if (words.reading) WordsNote.Busy("Loading…") else when (words.sent) {
    Sent.OnItsWay -> WordsNote.Busy("Saving…")
    Sent.Looking -> WordsNote.Busy("Your computer didn’t answer. Looking whether this was saved…")
    Sent.Unsure -> WordsNote.LookUp("Your computer didn’t answer, so it is not sure whether this was saved. Your words are kept here.")
    Sent.NotThere -> WordsNote.SendAgain("Your computer didn’t answer, and this is not among what it has saved. Send it again?")
    Sent.No -> when {
        words.problem != null -> WordsNote.Problem(words.problem)
        words.text.isNotBlank() && detailProblem(words.text) != null -> WordsNote.Problem(detailProblem(words.text)!!)
        words.standing == Standing.Changed ->
            WordsNote.ReadAgain("This changed on your computer while you were writing. Your words are still here. Read it again before you save.")
        words.standing == Standing.Gone ->
            WordsNote.Gone("This was corrected or removed on your computer. Your words are still here. You can save them as something new.")
        else -> null
    }
}

/** What a line of unsaved words is called: how they begin, or, while the box is empty, what they are to correct. */
internal fun nameOf(words: UnsavedWords): String =
    listOfNotNull(words.text, words.of?.text).firstNotNullOfOrNull { text -> text.lineSequence().map(String::trim).firstOrNull(String::isNotEmpty) }.orEmpty()

/** Words that only this phone has are said to be kept, unless the note on them says it already. */
internal fun saysKept(words: UnsavedWords) = words.unsaved && words.problem != NOT_READ_AGAIN && noteOn(words) !is WordsNote.Busy

// ---------------------------------------------------------------------------------------
// The home page, line by line
// ---------------------------------------------------------------------------------------

internal sealed interface KnowledgeLine {
    val key: String

    data object Loading : KnowledgeLine {
        override val key get() = "loading"
    }
    /** Nothing was read yet, and the computer cannot be asked. */
    data object NotYet : KnowledgeLine {
        override val key get() = "not-yet"
    }
    /** Nothing of the page, or nothing newer of it, could be read. */
    data class Failed(val why: String) : KnowledgeLine {
        override val key get() = "failed"
    }
    /** Words that only this phone has. They stand above everything, so that nobody has to look for them. */
    data class Unsaved(val of: String, val name: String) : KnowledgeLine {
        override val key get() = "unsaved-$of"
    }
    data class Waiting(val count: Long) : KnowledgeLine {
        override val key get() = "waiting"
    }
    /** @property leads **See all** leads to the whole of it. @property total how many that are, when there are more than stand here. */
    data class Title(val part: KnowledgePart, val leads: Boolean, val total: Long? = null) : KnowledgeLine {
        override val key get() = "title-${part.wire}"
    }
    data class Row(val part: KnowledgePart, val row: KnowledgeRow) : KnowledgeLine {
        override val key get() = "${part.wire}-${row.id}"
    }
    /** They stand beside each other, so they are one line. */
    data class Faces(val people: List<KnownPerson>) : KnowledgeLine {
        override val key get() = "faces"
    }
    data class Map(val total: Long?) : KnowledgeLine {
        override val key get() = "map"
    }
    data class Empty(val part: KnowledgePart) : KnowledgeLine {
        override val key get() = "empty-${part.wire}"
    }
    data class PartFailed(val part: KnowledgePart, val why: String) : KnowledgeLine {
        override val key get() = "failed-${part.wire}"
    }
}

/**
 * Every part keeps its place, whether something is in it, nothing is, or it could not be read.
 *
 * @param connected the computer can be asked. While it cannot, the app says so above the page, and
 *   nothing here repeats it. What could not be read is read by itself once it can.
 */
internal fun knowledgeLines(state: KnowledgeState, connected: Boolean = true): List<KnowledgeLine> = buildList {
    val problem = state.problem?.takeIf { connected }
    problem?.let { add(KnowledgeLine.Failed(it)) }
    state.unsaved.forEach { (key, words) -> add(KnowledgeLine.Unsaved(key, nameOf(words))) }
    val home = state.home
    if (home == null) {
        if (!connected && !state.reading) add(KnowledgeLine.NotYet) else if (problem == null) add(KnowledgeLine.Loading)
        return@buildList
    }
    home.waiting?.takeIf { it > 0 }?.let { add(KnowledgeLine.Waiting(it)) }

    fun <T : KnowledgeRow> part(part: KnowledgePart, peek: KnowledgePeek<T>, rows: (List<T>) -> Unit) {
        add(KnowledgeLine.Title(part, leads = peek.problem == null && !peek.empty, peek.total?.takeIf { it > peek.items.size }))
        when {
            peek.problem != null -> add(KnowledgeLine.PartFailed(part, peek.problem))
            peek.empty -> add(KnowledgeLine.Empty(part))
            else -> rows(peek.items)
        }
    }
    part(KnowledgePart.AboutYou, home.aboutYou) { rows -> rows.forEach { add(KnowledgeLine.Row(KnowledgePart.AboutYou, it)) } }
    part(KnowledgePart.Folders, home.folders) { rows -> rows.forEach { add(KnowledgeLine.Row(KnowledgePart.Folders, it)) } }
    part(KnowledgePart.People, home.people) { add(KnowledgeLine.Faces(it)) }

    add(KnowledgeLine.Title(KnowledgePart.Links, leads = false))
    when {
        home.links.problem != null -> add(KnowledgeLine.PartFailed(KnowledgePart.Links, home.links.problem))
        home.links.total == 0L -> add(KnowledgeLine.Empty(KnowledgePart.Links))
        else -> add(KnowledgeLine.Map(home.links.total))
    }
}

/** "See all 14", or without a number when that is not known, or all of them stand here. */
internal fun seeAll(line: KnowledgeLine.Title): String? =
    if (!line.leads) null else listOfNotNull("See all", line.total).joinToString(" ")

// ---------------------------------------------------------------------------------------
// The results, line by line
// ---------------------------------------------------------------------------------------

/** How many of one kind are shown while everything is. Its name leads to all of them. */
private const val OF_EACH = 3

internal sealed interface FoundLine {
    val key: String

    /** How many there are, said aloud when it changes. */
    data class Count(val count: Int) : FoundLine {
        override val key get() = "count"
    }
    data class Title(val words: String, val all: HitGroup? = null, val count: Int = 0) : FoundLine {
        override val key get() = "title-$words"
    }
    data class Hit(val place: Int, val hit: KnowledgeHit) : FoundLine {
        override val key get() = "hit-$place"
    }
    data class NoMatch(val words: String, val group: HitGroup?) : FoundLine {
        override val key get() = "none"
    }
    data object Looking : FoundLine {
        override val key get() = "looking"
    }
    data class Failed(val why: String) : FoundLine {
        override val key get() = "failed"
    }
    /** What the computer wants said about the search, such as a folder that is still being read. */
    data class Told(val words: String) : FoundLine {
        override val key get() = "told"
    }
}

/**
 * The best match stands first and by itself. The rest keeps the computer's order, gathered by
 * kind: the kind of the better match comes first.
 */
internal fun foundLines(search: KnowledgeSearch): List<FoundLine> = buildList {
    search.problem?.let {
        add(FoundLine.Failed(it))
        return@buildList
    }
    val hits = search.found?.items.orEmpty().withIndex().toList()
    val shown = search.shown
    when {
        shown.isEmpty() && !search.answered -> add(FoundLine.Looking)
        shown.isEmpty() -> add(FoundLine.NoMatch(search.words, search.group))
        search.group != null -> {
            add(FoundLine.Count(shown.size))
            hits.filter { it.value.group == search.group }.forEach { add(FoundLine.Hit(it.index, it.value)) }
        }
        else -> {
            add(FoundLine.Count(shown.size))
            add(FoundLine.Title("Best match"))
            add(FoundLine.Hit(hits.first().index, hits.first().value))
            hits.drop(1).groupBy { it.value.group }.forEach { (group, rows) ->
                add(FoundLine.Title(group.label, group.takeIf { rows.size > OF_EACH }, hits.count { it.value.group == group }))
                rows.take(OF_EACH).forEach { add(FoundLine.Hit(it.index, it.value)) }
            }
        }
    }
    if (search.answered) search.found?.note?.let { add(FoundLine.Told(it)) }
}

/** What a list says in place of its rows. Null while there are rows, or an answer is still to come. */
internal fun nothingIn(part: KnowledgePart, list: KnowledgeList): String? = when {
    !list.empty -> null
    list.words.isNotEmpty() -> noMatch(list.words)
    else -> nothingYet(part)
}

/** A search box for a list is worth its place once the list is longer than a screen. It stays while it is used. */
internal fun searchesList(list: KnowledgeList): Boolean = list.typed.isNotEmpty() || (list.total ?: 0L) > 8 || list.next != null

// ---------------------------------------------------------------------------------------
// Where the person is
// ---------------------------------------------------------------------------------------

/** What is open over the list it was chosen in, or beside it. */
internal sealed interface KnowledgeOpen {
    /** @property old the person chose this version itself, which no longer stands. Any other leads to the one that does. */
    data class Item(val ref: KnowledgeRef, val old: Boolean = false) : KnowledgeOpen

    /** A result that has no page of its own here: its wording, and where it leads. */
    data class Result(val hit: KnowledgeHit) : KnowledgeOpen

    /** Saved work, read here. */
    data class Work(val item: LibraryItem) : KnowledgeOpen
}

/** What is opened from a line of a list. */
internal fun opens(part: KnowledgePart, row: KnowledgeRow) =
    KnowledgeOpen.Item(KnowledgeRef(part, row.id), old = row is SavedDetail && !row.current)

/** What an opened thing is called now. */
internal fun KnowledgeState.shown(open: KnowledgeOpen.Item): KnowledgeRef = if (open.old) open.ref else latest(open.ref)

/** Details and people open as what they are. Of everything else the wording that matched is shown first. */
internal fun opens(hit: KnowledgeHit): KnowledgeOpen {
    val ref = hit.open as? KnowledgeRef
    return if (ref != null && (ref.part != KnowledgePart.Folders || hit.group != HitGroup.Files)) KnowledgeOpen.Item(ref) else KnowledgeOpen.Result(hit)
}

/** The saved work behind a result. It is only read, so nothing more has to be known of it. */
internal fun workOf(hit: KnowledgeHit): LibraryItem? = (hit.open as? HitTarget.SavedWork)?.let {
    LibraryItem(it.id, hit.title, LibraryKind.Saved, it.updated, emptyList(), null, "")
}

/** The project a result leads to, under its own name: the result may be a task or a meeting in it. */
internal fun projectOf(hit: KnowledgeHit, open: HitTarget.Project) = LibraryProject(open.id, open.name ?: hit.title, 1L)

/**
 * Where the person is in Knowledge. Held above every layout, and with the computer it belongs to,
 * so folding, resizing, a reconnect and the computer's window closing change nothing about it.
 */
@Stable
internal class KnowledgePlaces {
    /** Knowledge stands in place of what More shows. */
    var open by mutableStateOf(false)
        private set
    /** The full list that is open. Null is the home page. */
    var part by mutableStateOf<KnowledgePart?>(null)
        private set
    private var over by mutableStateOf(emptyList<KnowledgeOpen>())
    val front: KnowledgeOpen? get() = over.lastOrNull()

    /** Which parts of the saved work that is open were read, so that folding keeps the place. */
    var readerOffsets by mutableStateOf(listOf(0L))
    /** The person asked for the box to write in. It is given to them once. */
    var writes by mutableStateOf(false)
    /** The words that the results, and the open list, were scrolled to the top for. */
    var foundFor: String? = null
    var listedFor: String? = null
    /** What was in front last, so that leaving it is noticed. */
    var before: KnowledgeRef? = null

    val home = ListPlace()
    val found = ListPlace()
    var list = ListPlace()
        private set

    /** The open chat was reached from a detail. Back leads to that detail, once. */
    var inChat by mutableStateOf(false)
        private set

    /** To the chat that a detail comes from. Everything here stays as it is. */
    fun toChat() {
        inChat = true
    }

    /** The person went somewhere by themselves: Back leads nowhere special any more. */
    fun forgetWay() {
        inChat = false
    }

    /** Opens the home page, from its top. */
    fun start() {
        open = true
        part = null
        over = emptyList()
        home.list.requestScrollToItem(0)
    }

    /** Away from Knowledge. [comeBack] finds everything as it was. */
    fun leave() {
        open = false
    }

    fun comeBack() {
        open = true
    }

    fun showAll(next: KnowledgePart) {
        if (part != next) {
            list = ListPlace()
            listedFor = null
        }
        part = next
        over = emptyList()
    }

    /** To the box for something new. */
    fun tell() {
        showAll(KnowledgePart.AboutYou)
        writes = true
    }

    /** Chosen in the list: it takes the place of what was open beside it. */
    fun choose(next: KnowledgeOpen) {
        // Already open: what is being read or written there stays. Only the way to it is another.
        if (front == next) over = listOf(next) else open(listOf(next))
    }

    /** Chosen in what is open: Back leads there again. */
    fun further(next: KnowledgeOpen) {
        if (front != next) open(over + next)
    }

    fun close() = open(over.dropLast(1))

    /** It is open now, also under the name it had before a correction. */
    fun shows(state: KnowledgeState, item: KnowledgeOpen.Item): Boolean = (front as? KnowledgeOpen.Item)?.let { state.shown(it) == state.shown(item) } == true

    /**
     * What was removed is open no longer, also not under the name it had before a correction. Whoever
     * chose it among what is no longer used may read it.
     */
    fun forget(state: KnowledgeState) {
        val left = over.filterNot { it is KnowledgeOpen.Item && !it.old && it.ref.part == KnowledgePart.AboutYou && state.shown(it).id in state.removed }
        if (left.size != over.size) open(left)
    }

    /**
     * From a detail that is gone to what was saved in its place, or, where the computer does not say
     * which that is, to the top of the list. Whoever went on meanwhile is led nowhere.
     *
     * @return whether that list is to be read.
     */
    fun toNew(state: KnowledgeState, saved: SavedAsNew): Boolean {
        val item = (front as? KnowledgeOpen.Item)?.takeIf { it.ref.part == KnowledgePart.AboutYou } ?: return false
        if (saved.of != item.ref.id && saved.of != state.shown(item).id) return false
        if (saved.id != null) {
            over = over.dropLast(1) + KnowledgeOpen.Item(KnowledgeRef(KnowledgePart.AboutYou, saved.id))
            return false
        }
        showAll(KnowledgePart.AboutYou)
        list.list.requestScrollToItem(0)
        return true
    }

    private fun open(next: List<KnowledgeOpen>) {
        if (next.lastOrNull() is KnowledgeOpen.Work) readerOffsets = listOf(0L)
        over = next
    }

    fun toHome() {
        part = null
        over = emptyList()
    }

    /** One step back. @return false where that leads out of Knowledge. */
    fun back(searching: Boolean, endSearch: () -> Unit): Boolean {
        when {
            over.isNotEmpty() -> close()
            part != null -> toHome()
            searching -> endSearch()
            else -> return false
        }
        return true
    }

    /** What the arrow of an opened thing leads back to. */
    fun backFromItem(searching: Boolean): String = when {
        over.size > 1 -> if (over[over.size - 2] is KnowledgeOpen.Result) "Back to the result" else "Back"
        part != null -> "Back to ${part!!.title}"
        searching -> "Back to the results"
        else -> "Back to Knowledge"
    }

    /** The screen is gone, and with it everything of it that the lists held. */
    fun letGo() {
        home.letGo()
        found.letGo()
        list.letGo()
    }
}

/** Keyed weakly, and holding nothing of the store or of a screen that is gone. */
private val everywhere = WeakHashMap<RemoteStore, KnowledgePlaces>()

/** Where the person is with [store]'s computer, also after Android made the screen anew or Settings took its place. */
internal fun knowledgePlaces(store: RemoteStore): KnowledgePlaces = everywhere.getOrPut(store) { KnowledgePlaces() }

/** An unsaved piece of writing leads to where it is written. */
internal fun KnowledgePlaces.goOn(key: String) = if (key == NEW) tell() else choose(KnowledgeOpen.Item(KnowledgeRef(KnowledgePart.AboutYou, key)))
