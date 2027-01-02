/*
 * What the Artifacts pages keep while one page gives way to another. Folding, turning the phone or
 * opening an item replaces the list or the reader with a new one, which carries on from here.
 * Nothing is written to storage, and none of it outlives the connection it came from.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.*
import androidx.compose.runtime.*
import java.util.WeakHashMap
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** One search of the library and the pages of it read so far. */
@Stable
internal class Listing(val request: LibraryQuery, val refresh: Int) {
    var offset by mutableLongStateOf(0L)
        private set
    var locations by mutableStateOf(emptyList<SelectedWork>())
        private set
    var page by mutableStateOf<LibraryPage?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(true)
        private set

    fun more(next: Long) {
        offset = next
        problem = null
        loading = true
    }

    fun answered(from: LibraryQuery, reply: Outcome<LibraryPage>) {
        when (reply) {
            is Outcome.Ok -> {
                page = reply.value
                locations = (locations + reply.value.items.map { SelectedWork(it, from) }).distinctBy { it.item.key }
            }
            is Outcome.Failed -> problem = reply.message
        }
        loading = false
    }
}

/** The open part of an item, and how far down it was read (0 to 1). */
internal class ReadPart(val item: LibraryItem, val project: String?, val offset: Long, val text: LibraryText) {
    var progress = 0f
}

/**
 * First lines of items for their tiles, read with the same request that opens one. Two at a time.
 * An item that could not be read keeps its icon until the person refreshes the list. While the
 * computer is out of reach nothing is asked, and no item counts as failed for it.
 */
@Stable
internal class PreviewLoader {
    private data class Key(val item: Any, val updated: Long)

    private val known = mutableStateMapOf<Key, List<PreviewLine>>()
    private val failed = mutableSetOf<Key>()
    private val turns = Semaphore(2)

    /** Set once the computer cannot be reached, so that the other tiles do not each wait to find out. */
    private var stopped = false

    /** Goes up when reading may go on, so that the tiles on screen ask again. */
    var round by mutableIntStateOf(0)
        private set

    fun lines(item: LibraryItem): List<PreviewLine> = known[Key(item.key, item.updated)].orEmpty()

    suspend fun load(item: LibraryItem, read: suspend () -> Outcome<LibraryText>) {
        val key = Key(item.key, item.updated)
        if (!hasPreview(item.kind, item.detail) || key in known || stopped) return
        turns.withPermit {
            if (key in known || stopped) return
            // A tile that left gives up its place in the queue above. A read already sent is left to
            // finish: its answer is on the way, and the rest of the app uses the same connection.
            when (val reply = withContext(NonCancellable) { read() }) {
                is Outcome.Ok -> known[key] = previewLines(item.kind, item.detail, item.title, reply.value.text)
                is Outcome.Failed -> if (reply.code in UNREACHABLE) stopped = true else {
                    failed += key
                    known[key] = emptyList()
                }
            }
        }
    }

    /** The computer is there again: it answered for the list, or the phone is connected once more. */
    fun reachable() {
        if (!stopped) return
        stopped = false
        round++
    }

    /** The person pressed refresh: what failed may be read once more. */
    fun allowAgain() {
        failed.forEach(known::remove)
        failed.clear()
        stopped = false
        round++
    }

    private companion object {
        val UNREACHABLE = setOf(ErrorCode.Unreachable, ErrorCode.NotPaired, ErrorCode.Disabled)
    }
}

internal class ArtifactMemory {
    val previews = PreviewLoader()

    /** Where the list was left: 0 at its top, otherwise one more than the place of its first item. See [listPlace]. */
    var firstItem = 0
    var firstOffset = 0
    var tabsScrolled = 0

    /** Pages on screen. A page that replaces another is composed while the other is still counted. */
    var lists = 0
    var readers = 0

    private var listing: Listing? = null
    private var part: ReadPart? = null

    /** The list as it was left, if it is being replaced right now. Opened afresh, it is read afresh. */
    fun listing(request: LibraryQuery, refresh: Int): Listing =
        listing?.takeIf { lists + readers > 0 && it.request == request && it.refresh == refresh }
            ?: Listing(request, refresh).also {
                listing = it
                firstItem = 0
                firstOffset = 0
            }

    fun part(item: LibraryItem, project: String?, offset: Long): ReadPart? =
        part?.takeIf { readers > 0 && it.item == item && it.project == project && it.offset == offset }

    fun keep(read: ReadPart) {
        part = read
    }
}

/** Keyed weakly, and holding nothing of the screen, so leaving a computer lets go of its text. */
private val memories = WeakHashMap<RemoteStore, ArtifactMemory>()

internal fun artifactMemory(store: RemoteStore): ArtifactMemory = memories.getOrPut(store) { ArtifactMemory() }
