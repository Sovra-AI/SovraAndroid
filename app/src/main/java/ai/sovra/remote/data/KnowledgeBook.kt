/*
 * What Sovra knows, as far as the phone has read it, and everything that is done about it. It
 * belongs to one paired computer and outlives every page that shows it. A change is sent once:
 * after a lost answer only a new reading says what the computer has, and only the person sends
 * words again.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.HitGroup
import ai.sovra.remote.protocol.KNOWLEDGE_UNSUPPORTED
import ai.sovra.remote.protocol.KnowledgeChange
import ai.sovra.remote.protocol.KnowledgeChanged
import ai.sovra.remote.protocol.KnowledgeFound
import ai.sovra.remote.protocol.KnowledgeHome
import ai.sovra.remote.protocol.KnowledgeItem
import ai.sovra.remote.protocol.KnowledgeListQuery
import ai.sovra.remote.protocol.KnowledgePart
import ai.sovra.remote.protocol.KnowledgePeek
import ai.sovra.remote.protocol.KnowledgeRef
import ai.sovra.remote.protocol.KnowledgeRow
import ai.sovra.remote.protocol.KnownFolder
import ai.sovra.remote.protocol.OpenDetail
import ai.sovra.remote.protocol.OpenFolder
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.Priority
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.SavedDetail
import ai.sovra.remote.protocol.detailProblem
import ai.sovra.remote.protocol.fail
import ai.sovra.remote.protocol.knowledgeWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** From the last letter until the computer is asked. */
internal const val ASK_AFTER_MS = 300L

/** How many opened things are kept, to be there at once when they are opened again. */
private const val KEPT_OPEN = 12

private const val NO_COMPUTER = "Reconnect to your computer and try again."
internal const val MAYBE_DONE = "Your computer didn’t answer, so this may or may not be done. Look here before you try again."
internal const val CHANGED_MEANWHILE = "This changed on your computer in the meantime, so nothing was done. Look at it again."

/** @property good it was done. Otherwise it says why not. */
internal data class KnowledgeNotice(val words: String, val good: Boolean)

/**
 * @property typed what stands in the search box.
 * @property words the same as the computer is asked for it. Empty shows the whole list.
 * @property items what was read last. While [typed] is new, it is still about the words before.
 * @property asked the words that [items] answer. Null before the first answer.
 */
internal data class KnowledgeList(
    val typed: String = "",
    val words: String = "",
    val past: Boolean = false,
    val items: List<KnowledgeRow> = emptyList(),
    val asked: String? = null,
    val total: Long? = null,
    val next: String? = null,
    val reading: Boolean = false,
    val readingMore: Boolean = false,
    val problem: String? = null,
    val moreProblem: String? = null,
) {
    val read get() = asked != null

    /** The answer to what stands in the box is that there is nothing. */
    val empty get() = asked == words && items.isEmpty() && !reading && problem == null
}

internal data class OpenedItem(val item: KnowledgeItem? = null, val reading: Boolean = false, val problem: String? = null)

/**
 * @property found the last answer. It stays in sight while newer words are looked for, so that the
 *   page does not go blank at every letter.
 * @property group what of it is shown. Null is everything.
 */
internal data class KnowledgeSearch(
    val typed: String = "",
    val words: String = "",
    val found: KnowledgeFound? = null,
    val looking: Boolean = false,
    val problem: String? = null,
    val group: HitGroup? = null,
) {
    val open get() = words.isNotEmpty()
    val answered get() = found != null && found.query == words
    val shown get() = found?.takeIf { answered || looking }?.items?.filter { group == null || it.group == group }.orEmpty()
}

/**
 * @property tooOld the computer does not know these questions.
 * @property writing what the person wrote and the computer does not have.
 * @property doing what a change is on its way for, by [KnowledgeChange.about].
 * @property switching where the switch is being put.
 * @property newer which version took the place of a detail that was corrected.
 * @property removed what was removed here. Nothing shows it any more.
 */
internal data class KnowledgeState(
    val home: KnowledgeHome? = null,
    val reading: Boolean = false,
    val problem: String? = null,
    val tooOld: Boolean = false,
    val lists: Map<KnowledgePart, KnowledgeList> = emptyMap(),
    val opened: Map<KnowledgeRef, OpenedItem> = emptyMap(),
    val search: KnowledgeSearch = KnowledgeSearch(),
    val writing: Writing = emptyMap(),
    val doing: Set<String> = emptySet(),
    val switching: Boolean? = null,
    val newer: Map<String, String> = emptyMap(),
    val removed: Set<String> = emptySet(),
    val notice: KnowledgeNotice? = null,
) {
    fun list(part: KnowledgePart) = lists[part] ?: KnowledgeList()

    /** The same thing as it is called now. */
    fun latest(ref: KnowledgeRef): KnowledgeRef {
        if (ref.part != KnowledgePart.AboutYou) return ref
        var id = ref.id
        // A computer that answers in a circle must not hold the phone.
        repeat(newer.size) { id = newer[id] ?: return ref.copy(id = id) }
        return ref.copy(id = id)
    }

    /** The correction of this detail, also when it was begun on the version before. */
    fun correction(id: String) = writing.entries.firstOrNull { (key, _) -> key != NEW && latest(KnowledgeRef(KnowledgePart.AboutYou, key)).id == id }

    /** Words that wait to be saved, the new ones first. */
    val unsaved get() = writing.entries.filter { it.value.unsaved }.sortedBy { it.key != NEW }

    /** Something is being read on the computer or is about to be, so what is shown changes by itself. */
    val foldersMove get() = (home?.folders?.items.orEmpty() + lists[KnowledgePart.Folders]?.items.orEmpty())
        .any { it is KnownFolder && it.beingRead }
}

/** What a change is about: only one at a time is on its way for each. */
internal val KnowledgeChange.about: String get() = when (this) {
    is KnowledgeChange.Remember -> "new"
    is KnowledgeChange.Correct -> "detail:$id"
    is KnowledgeChange.Remove -> "detail:$id"
    is KnowledgeChange.SetRemembering -> "switch"
    is KnowledgeChange.Decide -> "waiting:$id"
    is KnowledgeChange.ReadAgain -> "folder:$id"
    is KnowledgeChange.StopReading -> "folder:$id"
}

/**
 * One question at a time. While it is on its way only the newest wish is kept: what was typed in
 * between is never asked, and nothing waits behind a slow connection in a row.
 *
 * @param ask reads what is wished for when it starts, and drops its answer when that has changed.
 */
internal class AskingTurn(private val launch: (suspend () -> Unit) -> Job, private val ask: suspend () -> Unit) {
    private var waiting: Job? = null
    private var asking: Job? = null
    private var again = false

    /** Once nobody has asked for this long. */
    fun soon(afterMs: Long) {
        waiting?.cancel()
        waiting = launch {
            delay(afterMs)
            start()
        }
    }

    fun atOnce() {
        waiting?.cancel()
        start()
    }

    /** What was wished for is no longer. An answer on its way finds that out by itself. */
    fun never() {
        waiting?.cancel()
        again = false
    }

    private fun start() {
        again = true
        if (asking?.isActive == true) return
        asking = launch {
            while (again) {
                again = false
                ask()
            }
        }
    }
}

/**
 * @param shelf keeps unsaved words while the app is closed. What is on it is in the book at once.
 * @param clock what time it is, for a detail that was saved just now.
 */
internal class KnowledgeBook(
    private val scope: CoroutineScope,
    private val shelf: KnowledgeShelf? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val client: suspend () -> RemoteClient?,
) {
    private var shelved = shelf?.read().orEmpty()
    private val current = MutableStateFlow(KnowledgeState(writing = shelved))
    val state = current.asStateFlow()
    private var now: KnowledgeState
        get() = current.value
        set(value) {
            val before = current.value
            current.value = value
            if (before.writing != value.writing) keepSoon()
        }

    private var jobs = emptyList<Job>()
    private var left = false

    private fun launch(work: suspend () -> Unit): Job {
        val job = scope.launch { work() }
        jobs = jobs.filter { it.isActive } + job
        return job
    }

    private suspend fun <T> ask(question: suspend (RemoteClient) -> Outcome<T>): Outcome<T> =
        client()?.let { question(it) } ?: fail(ErrorCode.Unreachable, NO_COMPUTER)

    // ---- Keeping what was written ----

    private var keeping: Job? = null

    private fun keepSoon() {
        keeping?.cancel()
        if (shelf == null || left) return
        if (now.unsaved.isEmpty()) keep() else keeping = launch {
            delay(KEEP_AFTER_MS)
            keep()
        }
    }

    /** Writes down what is not saved, now: the app is leaving the screen. */
    fun keep() {
        if (left) return
        val unsaved = now.writing.filterValues { it.unsaved }
        if (unsaved == shelved) return
        shelf?.write(unsaved)
        shelved = unsaved
    }

    /** Another computer is chosen. What is not saved stays on the shelf until this one is chosen again. */
    fun leave() {
        keep()
        left = true
        reset()
    }

    /** This computer is gone. An answer that still comes changes nothing. */
    fun reset() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        now = KnowledgeState()
    }

    // ---- The home page ----

    private var quiet = false
    private val homeTurn = AskingTurn(::launch) {
        val priority = if (quiet) Priority.Background else Priority.User
        quiet = true
        when (val reply = ask { it.knowledge(priority) }) {
            is Outcome.Ok -> {
                now = now.copy(home = reply.value, reading = false, problem = null, tooOld = false)
                followFolders(reply.value.folders.items)
            }
            is Outcome.Failed ->
                if (reply.message == KNOWLEDGE_UNSUPPORTED) now = now.copy(home = null, reading = false, problem = null, tooOld = true)
                // Nobody asked for a quiet look, and what is shown is still what was read last.
                else if (now.reading) now = now.copy(reading = false, problem = reply.message)
        }
    }

    fun refresh() {
        quiet = false
        now = now.copy(reading = true)
        homeTurn.atOnce()
    }

    /** Reads what was never read, and what failed while the computer was away. */
    fun arrive() {
        val seen = now
        if (seen.home == null || seen.problem != null) refresh()
        for ((part, list) in seen.lists) if (list.problem != null) readAgain(part)
        for ((ref, item) in seen.opened) if (item.problem != null) open(ref)
        if (seen.search.problem != null) searchAgain()
    }

    /** What moves by itself, without a word about it. */
    fun glance() {
        if (!now.reading) {
            quiet = true
            homeTurn.atOnce()
        }
        val folders = now.lists[KnowledgePart.Folders] ?: return
        if (folders.read && !folders.reading) launch {
            val reply = ask { it.knowledgeList(KnowledgeListQuery(KnowledgePart.Folders), Priority.Background) }
            if (reply is Outcome.Ok) followFolders(reply.value.items.filterIsInstance<KnownFolder>())
        }
    }

    /** Wherever one of them is shown, it says the same. */
    private fun followFolders(read: List<KnownFolder>) {
        val rows = read.associateBy { it.id }
        fun newest(row: KnownFolder) = rows[row.id] ?: row
        val ended = now.opened.filter { (ref, opened) ->
            val before = opened.item as? OpenFolder ?: return@filter false
            before.row.beingRead && rows[ref.id]?.let { !it.beingRead } == true
        }.keys
        now = now.copy(
            home = now.home?.let { it.copy(folders = it.folders.copy(items = it.folders.items.map(::newest))) },
            lists = now.lists.mapValues { (part, list) ->
                if (part == KnowledgePart.Folders) list.copy(items = list.items.map { newest(it as KnownFolder) }) else list
            },
            opened = now.opened.mapValues { (_, opened) ->
                (opened.item as? OpenFolder)?.let { opened.copy(item = it.copy(row = newest(it.row))) } ?: opened
            },
        )
        // How many files it has now, and what could not be read, is only said by the folder itself.
        ended.forEach(::open)
    }

    // ---- The long lists ----

    private val listTurns = mutableMapOf<KnowledgePart, AskingTurn>()

    private fun put(part: KnowledgePart, change: (KnowledgeList) -> KnowledgeList) {
        now = now.copy(lists = now.lists + (part to change(now.list(part))))
    }

    private fun turn(part: KnowledgePart) = listTurns.getOrPut(part) {
        AskingTurn(::launch) {
            val wanted = now.list(part)
            val reply = ask { it.knowledgeList(KnowledgeListQuery(part, wanted.words, past = wanted.past)) }
            val then = now.list(part)
            // What was asked for meanwhile is asked next.
            if (then.words != wanted.words || then.past != wanted.past) return@AskingTurn
            put(part) {
                when (reply) {
                    is Outcome.Ok -> it.copy(
                        items = reply.value.items, asked = wanted.words, total = reply.value.total, next = reply.value.next,
                        reading = false, readingMore = false, problem = null, moreProblem = null,
                    )
                    is Outcome.Failed -> it.copy(reading = false, problem = reply.message)
                }
            }
        }
    }

    /** The person goes to this list: all of it. What was read of it before is there until the answer comes. */
    fun look(part: KnowledgePart) {
        val list = now.list(part)
        if (list.words.isNotEmpty() || list.past) put(part) { KnowledgeList() } else put(part) { it.copy(typed = "") }
        readAgain(part)
    }

    fun readAgain(part: KnowledgePart) {
        put(part) { it.copy(reading = true, problem = null) }
        turn(part).atOnce()
    }

    fun find(part: KnowledgePart, typed: String) {
        val words = knowledgeWords(typed)
        val same = words == now.list(part).words
        put(part) { it.copy(typed = typed, words = words, reading = it.reading || !same, problem = if (same) it.problem else null) }
        // Nobody waits for more letters when the box is empty.
        if (!same) turn(part).let { if (words.isEmpty()) it.atOnce() else it.soon(ASK_AFTER_MS) }
    }

    /** Also what was corrected and what was removed. */
    fun showPast(past: Boolean) {
        if (now.list(KnowledgePart.AboutYou).past == past) return
        put(KnowledgePart.AboutYou) { it.copy(past = past) }
        readAgain(KnowledgePart.AboutYou)
    }

    fun more(part: KnowledgePart) {
        val from = now.list(part)
        val after = from.next ?: return
        if (from.reading || from.readingMore || from.asked != from.words) return
        put(part) { it.copy(readingMore = true, moreProblem = null) }
        launch {
            val reply = ask { it.knowledgeList(KnowledgeListQuery(part, from.words, after, from.past)) }
            val then = now.list(part)
            // It was read anew or asked for something else: this page belongs to another list.
            if (then.next != after || !then.readingMore) return@launch
            if (then.words != from.words || then.past != from.past) {
                put(part) { it.copy(readingMore = false) }
                return@launch
            }
            put(part) {
                when (reply) {
                    // A row that moved down since the last page comes a second time.
                    is Outcome.Ok -> it.copy(
                        items = (it.items + reply.value.items).distinctBy(KnowledgeRow::id), total = reply.value.total ?: it.total,
                        next = reply.value.next, readingMore = false,
                    )
                    is Outcome.Failed -> it.copy(readingMore = false, moreProblem = reply.message)
                }
            }
        }
    }

    // ---- One thing ----

    private fun put(ref: KnowledgeRef, change: (OpenedItem) -> OpenedItem) {
        val next = change(now.opened[ref] ?: OpenedItem())
        now = now.copy(opened = ((now.opened - ref) + (ref to next)).entries.toList().takeLast(KEPT_OPEN).associate { it.key to it.value })
    }

    /** Reads it, and shows what was read of it before until then. */
    fun open(ref: KnowledgeRef) {
        if (now.opened[ref]?.reading == true) return
        put(ref) { it.copy(reading = true, problem = null) }
        launch { read(ref) }
    }

    private suspend fun read(ref: KnowledgeRef): Outcome<KnowledgeItem> {
        val reply = ask { it.knowledgeItem(ref) }
        when (reply) {
            is Outcome.Failed -> put(ref) { it.copy(reading = false, problem = reply.message) }
            is Outcome.Ok -> {
                val id = reply.value.row.id
                put(ref) { OpenedItem(reply.value) }
                if (id != ref.id) {
                    // It has a newer version. Whoever looks at the old one is led there, and so is what they wrote for it.
                    now = now.copy(newer = now.newer + (ref.id to id))
                    put(ref.copy(id = id)) { OpenedItem(reply.value) }
                    now.writing[ref.id]?.takeIf { !it.still && it.standing == Standing.AsItWas }?.let { put(ref.id, it.copy(standing = Standing.Changed)) }
                }
            }
        }
        return reply
    }

    // ---- Search ----

    private val searchTurn = AskingTurn(::launch) {
        val words = now.search.words
        if (words.isEmpty()) return@AskingTurn
        val reply = ask { it.knowledgeSearch(words) }
        // A late answer to words that were typed before is none.
        if (now.search.words != words) return@AskingTurn
        now = now.copy(
            search = when (reply) {
                is Outcome.Ok -> now.search.copy(found = reply.value, looking = false, problem = null)
                is Outcome.Failed -> now.search.copy(found = null, looking = false, problem = reply.message)
            },
        )
    }

    fun search(typed: String) {
        val words = knowledgeWords(typed)
        val before = now.search
        when {
            words.isEmpty() -> {
                searchTurn.never()
                now = now.copy(search = KnowledgeSearch(typed = typed))
            }
            words == before.words -> now = now.copy(search = before.copy(typed = typed))
            else -> {
                now = now.copy(search = before.copy(typed = typed, words = words, looking = true, problem = null))
                searchTurn.soon(ASK_AFTER_MS)
            }
        }
    }

    fun searchAgain() {
        if (!now.search.open) return
        now = now.copy(search = now.search.copy(looking = true, problem = null))
        searchTurn.atOnce()
    }

    fun show(group: HitGroup?) {
        now = now.copy(search = now.search.copy(group = group))
    }

    // ---- What is written ----

    private fun put(key: String, words: UnsavedWords?) {
        now = now.copy(writing = if (words == null) now.writing - key else now.writing + (key to words))
    }

    /** Starts a correction, or goes on with the one that was left. */
    fun correct(detail: SavedDetail) {
        if (now.correction(detail.id) == null) put(detail.id, UnsavedWords(of = detail))
    }

    /** The page of this detail is left. A correction with nothing in it is none. */
    fun putDown(id: String) {
        now.correction(id)?.let { (key, words) -> if (!words.unsaved) put(key, null) }
    }

    /** @param key the detail these words correct, or [NEW]. */
    fun write(key: String, text: String) {
        val words = now.writing[key] ?: if (key == NEW) UnsavedWords() else return
        if (!words.still) put(key, if (key == NEW && text.isEmpty()) null else words.copy(text = text, problem = null))
    }

    /** The person lets go of the words. What is on its way is not dropped: its answer says how it ended. */
    fun cancel(key: String) {
        val words = now.writing[key] ?: return
        if (words.sent != Sent.OnItsWay && words.sent != Sent.Looking) put(key, null)
    }

    /** They did not arrive, and the person wants to change them first. */
    fun goOnWriting(key: String) {
        now.writing[key]?.takeIf { it.sent == Sent.NotThere }?.let { put(key, it.copy(sent = Sent.No)) }
    }

    /** Sends the words once. */
    fun save(key: String) {
        val words = now.writing[key] ?: return
        if (words.sent != Sent.No && words.sent != Sent.NotThere) return
        val problem = detailProblem(words.text)
        if (problem != null || !words.copy(sent = Sent.No).canSave) {
            put(key, words.copy(problem = problem))
            return
        }
        val change = words.change()
        put(key, words.copy(sent = Sent.OnItsWay, problem = null))
        now = now.copy(notice = null)
        // Whatever happens to the app from here on, it is known that they went out.
        keep()
        launch {
            when (val reply = ask { it.changeKnowledge(change) }) {
                is Outcome.Ok -> saved(key, words, reply.value)
                is Outcome.Failed -> when (reply.code) {
                    // Not paired: the computer let go of this phone while they were on their way, and nobody heard the answer.
                    ErrorCode.OutcomeUnknown, ErrorCode.NotPaired -> lookFor(key)
                    ErrorCode.StaleObservation -> put(key, words.copy(sent = Sent.No, standing = Standing.Changed, problem = null))
                    else -> put(key, words.copy(sent = Sent.No, problem = reply.message))
                }
            }
        }
    }

    /** Looks whether words that were sent have come to the computer. */
    fun check(key: String) {
        if (now.writing[key]?.sent == Sent.Unsure) launch { lookFor(key) }
    }

    /** Everything nobody knows about, when the person comes to the page. */
    fun checkAll() = now.writing.keys.toList().forEach(::check)

    private suspend fun lookFor(key: String) {
        val words = now.writing[key] ?: return
        put(key, words.copy(sent = Sent.Looking, problem = null))
        val unsure = words.copy(sent = Sent.Unsure, problem = null)
        val of = words.of?.takeIf { words.standing != Standing.Gone }
        val newest = when (val reply = ask { it.knowledgeList(KnowledgeListQuery(KnowledgePart.AboutYou)) }) {
            is Outcome.Failed -> return put(key, unsure)
            is Outcome.Ok -> reply.value.items.filterIsInstance<SavedDetail>()
        }
        newest.firstOrNull { sameWords(it.text, words.text) && it.id != of?.id }?.let {
            return saved(key, words, KnowledgeChanged("Saved.", it.id))
        }
        if (of == null) return put(key, words.copy(sent = Sent.NotThere, problem = null))
        when (val reply = ask { it.knowledgeItem(KnowledgeRef(KnowledgePart.AboutYou, of.id)) }) {
            is Outcome.Failed ->
                // The computer looked and has no such detail. Anything else says nothing about it.
                put(key, if (reply.code == ErrorCode.InvalidRequest) words.copy(sent = Sent.No, standing = Standing.Gone) else unsure)
            is Outcome.Ok -> {
                val row = reply.value.row as SavedDetail
                when {
                    sameWords(row.text, words.text) -> saved(key, words, KnowledgeChanged("Saved.", row.id))
                    row == of.copy(from = row.from) -> put(key, words.copy(sent = Sent.NotThere, problem = null))
                    else -> put(key, words.copy(sent = Sent.No, standing = Standing.Changed))
                }
            }
        }
    }

    private fun saved(key: String, words: UnsavedWords, reply: KnowledgeChanged) {
        put(key, null)
        val of = words.of?.takeIf { words.standing != Standing.Gone }
        now = now.copy(notice = KnowledgeNotice(reply.message, good = true))
        if (of != null) {
            val detail = of.copy(id = reply.id ?: of.id, text = words.text.trim(), saved = clock(), current = true)
            becomes(of, detail)
            open(KnowledgeRef(KnowledgePart.AboutYou, detail.id))
        } else if (now.lists[KnowledgePart.AboutYou]?.read == true) readAgain(KnowledgePart.AboutYou)
        glance()
    }

    /** Everywhere the old version was shown, the new one is. What was behind it stays behind it. */
    private fun becomes(old: SavedDetail, new: SavedDetail) {
        fun newest(row: KnowledgeRow) = if (row.id == old.id) new else row
        val before = KnowledgeRef(KnowledgePart.AboutYou, old.id)
        now.opened[before]?.item?.let { item ->
            if (item is OpenDetail && old.id != new.id) {
                put(before.copy(id = new.id)) { OpenedItem(item.copy(row = new, earlier = listOf(item.row.copy(current = false)) + item.earlier)) }
            }
        }
        now = now.copy(
            newer = if (old.id == new.id) now.newer else now.newer + (old.id to new.id),
            home = now.home?.let { home -> home.copy(aboutYou = home.aboutYou.copy(items = home.aboutYou.items.map { newest(it) as SavedDetail })) },
            lists = now.lists.mapValues { (part, list) ->
                if (part == KnowledgePart.AboutYou) list.copy(items = list.items.map(::newest)) else list
            },
        )
    }

    /** What the computer says now of a detail that changed while it was being corrected. The words stay. */
    fun readBefore(key: String) {
        val words = now.writing[key] ?: return
        val of = words.of ?: return
        val ref = KnowledgeRef(KnowledgePart.AboutYou, of.id)
        if (words.still || now.opened[ref]?.reading == true) return
        put(ref) { it.copy(reading = true, problem = null) }
        launch {
            val reply = read(ref)
            val then = now.writing[key] ?: return@launch
            when {
                reply is Outcome.Ok -> {
                    val row = reply.value.row as SavedDetail
                    if (!row.current) return@launch put(key, then.copy(standing = Standing.Gone, problem = null))
                    // The same words, now about the version that is there. They move with it.
                    now = now.copy(writing = now.writing - key + (row.id to then.copy(of = row, standing = Standing.AsItWas, problem = null)))
                }
                reply is Outcome.Failed && reply.code == ErrorCode.InvalidRequest ->
                    put(key, then.copy(standing = Standing.Gone, problem = null))
                else -> put(key, then.copy(problem = (reply as Outcome.Failed).message))
            }
        }
    }

    // ---- Everything else that changes something ----

    fun dismissNotice() {
        now = now.copy(notice = null)
    }

    /** Sent once. Of a lost answer the person is told, and what is shown is read again. */
    fun change(change: KnowledgeChange) {
        check(!change.addsWords) { "Words are kept until they are saved: save()" }
        val about = change.about
        if (about in now.doing) return
        now = now.copy(
            doing = now.doing + about, notice = null,
            switching = (change as? KnowledgeChange.SetRemembering)?.on ?: now.switching,
        )
        launch {
            val reply = ask { it.changeKnowledge(change) }
            now = now.copy(doing = now.doing - about)
            when (reply) {
                is Outcome.Ok -> {
                    now = now.copy(notice = KnowledgeNotice(reply.value.message, good = true))
                    done(change)
                    glance()
                }
                is Outcome.Failed -> {
                    val words = when (reply.code) {
                        ErrorCode.OutcomeUnknown, ErrorCode.NotPaired -> MAYBE_DONE
                        ErrorCode.StaleObservation -> CHANGED_MEANWHILE
                        else -> reply.message
                    }
                    now = now.copy(notice = KnowledgeNotice(words, good = false))
                    lookAgain(change)
                }
            }
            if (change is KnowledgeChange.SetRemembering) now = now.copy(switching = null)
        }
    }

    private fun done(change: KnowledgeChange) {
        when (change) {
            is KnowledgeChange.SetRemembering ->
                now = now.copy(home = now.home?.let { home -> home.copy(remembering = home.remembering?.copy(on = change.on)) })
            is KnowledgeChange.Remove -> {
                now.correction(change.id)?.let { put(it.key, null) }
                now = now.copy(
                    removed = now.removed + change.id,
                    opened = now.opened - KnowledgeRef(KnowledgePart.AboutYou, change.id),
                    home = now.home?.let { it.copy(aboutYou = it.aboutYou.without(change.id)) },
                    lists = without(KnowledgePart.AboutYou, change.id),
                    search = now.search.copy(found = now.search.found?.let { found ->
                        found.copy(items = found.items.filterNot { it.open == KnowledgeRef(KnowledgePart.AboutYou, change.id) })
                    }),
                )
            }
            is KnowledgeChange.Decide -> now = now.copy(
                home = now.home?.let { it.copy(waiting = it.waiting?.minus(1)?.coerceAtLeast(0)) },
                lists = without(KnowledgePart.Waiting, change.id),
            )
            is KnowledgeChange.ReadAgain, is KnowledgeChange.StopReading -> lookAgain(change)
            is KnowledgeChange.Remember, is KnowledgeChange.Correct -> Unit
        }
    }

    private fun <T : KnowledgeRow> KnowledgePeek<T>.without(id: String): KnowledgePeek<T> {
        val left = items.filterNot { it.id == id }
        return if (left.size == items.size) this else copy(items = left, total = total?.minus(1)?.coerceAtLeast(0))
    }

    private fun without(part: KnowledgePart, id: String) = now.lists.mapValues { (key, list) ->
        if (key != part || list.items.none { it.id == id }) list
        else list.copy(items = list.items.filterNot { it.id == id }, total = list.total?.minus(1)?.coerceAtLeast(0))
    }

    /** Reads what the change was about, wherever it is shown. */
    private fun lookAgain(change: KnowledgeChange) {
        val ref = when (change) {
            is KnowledgeChange.Remove -> KnowledgeRef(KnowledgePart.AboutYou, change.id)
            is KnowledgeChange.ReadAgain -> KnowledgeRef(KnowledgePart.Folders, change.id)
            is KnowledgeChange.StopReading -> KnowledgeRef(KnowledgePart.Folders, change.id)
            else -> null
        }
        if (ref != null && ref in now.opened) open(ref)
        val part = ref?.part ?: KnowledgePart.Waiting.takeIf { change is KnowledgeChange.Decide }
        if (part != null && part != KnowledgePart.Folders && now.lists[part]?.read == true) readAgain(part)
        glance()
    }
}
