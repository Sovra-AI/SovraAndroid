/*
 * Phone-side protocol client for Sovra Harness remote control.
 *
 * Follows the desktop contract in `SovraHarness/docs/remote-control.md` and the
 * reference client `crates/sovra-runtime/src/remote_reference.rs`:
 *
 * - Hello on every new connection; sequence restarts at 1 and is consumed even on error.
 * - Reads (inspect, screenshot) reconnect once automatically.
 * - Mutations never reconnect and are never replayed. A lost reply is `outcome_unknown`.
 * - Every mutation carries the revision of an inspection taken immediately before it,
 *   in the same session. `stale_observation` is refused before delivery, so retrying
 *   the inspect + mutation pair is safe; nothing else is retried.
 * - All calls are serialized: one request in flight per connection.
 */
package ai.sovra.remote.protocol

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    /**
     * @property windowClosed the computer said so itself: this needed Sovra's window, which is
     * closed, and nothing else is wrong. Its agents can still be read and answered.
     */
    data class Failed(val code: ErrorCode, val message: String, val windowClosed: Boolean = false) : Outcome<Nothing>
}

fun <T> ok(value: T): Outcome<T> = Outcome.Ok(value)
fun fail(code: ErrorCode, message: String): Outcome.Failed = Outcome.Failed(code, message)

/** A mutation is retried only on `stale_observation`, which the desktop rejects before delivery. */
private const val MAX_STALE_RETRIES = 4
private const val ATOMIC_SEND_UNSUPPORTED = "Update Sovra on your computer to send messages in one step."
// The legacy transport replies before admitting an unknown action to its session.
// Other invalid_request replies include deliberate refusals from a current computer.
private const val LEGACY_DECODE_ERROR = "Malformed remote request."
private const val KNOWLEDGE_UNCONFIRMED = "Your computer did not confirm this change."

enum class Priority { User, Background }

/**
 * 2-tier non-reentrant lock:
 * - [Priority.User] waiters always preempt queued [Priority.Background] waiters.
 * - Queued [Priority.Background] waiters with the same non-null `key` coalesce so
 *   polling timers never pile up behind a slow relay.
 */
internal class PriorityLock {
    private val state = Any()
    private var locked = false
    private val userQueue = ArrayDeque<Waiter>()
    private val backgroundQueue = ArrayDeque<Waiter>()

    private class Waiter(
        val key: String?,
        val ready: CompletableDeferred<Boolean> = CompletableDeferred(),
        val outcome: CompletableDeferred<Any?> = CompletableDeferred(),
    )

    suspend fun <T> withLock(
        priority: Priority = Priority.User,
        key: String? = null,
        block: suspend () -> T,
    ): T? {
        val waiter: Waiter? = synchronized(state) {
            if (!locked) {
                locked = true
                null
            } else {
                if (priority == Priority.Background && key != null &&
                    backgroundQueue.any { it.key == key && it.ready.isActive }
                ) {
                    return null
                }
                Waiter(key).also {
                    if (priority == Priority.User) userQueue.addLast(it)
                    else backgroundQueue.addLast(it)
                }
            }
        }
        return runWithWaiter(waiter, block)
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> withLockJoining(
        priority: Priority = Priority.User,
        key: String? = null,
        block: suspend () -> T,
    ): T {
        while (true) {
            var joinTarget: Waiter? = null
            val waiter: Waiter? = synchronized(state) {
                if (!locked) {
                    locked = true
                    null
                } else if (priority == Priority.Background && key != null) {
                    val existing = backgroundQueue.firstOrNull { it.key == key && it.ready.isActive }
                    if (existing != null) {
                        joinTarget = existing
                        null
                    } else {
                        Waiter(key).also { backgroundQueue.addLast(it) }
                    }
                } else {
                    Waiter(key).also {
                        if (priority == Priority.User) userQueue.addLast(it)
                        else backgroundQueue.addLast(it)
                    }
                }
            }
            val joining = joinTarget
            if (joining != null) {
                try {
                    return joining.outcome.await() as T
                } catch (_: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            return runWithWaiter(waiter, block)
        }
    }

    private suspend fun <T> runWithWaiter(waiter: Waiter?, block: suspend () -> T): T {
        if (waiter != null) {
            try {
                waiter.ready.await()
            } catch (cancelled: CancellationException) {
                val acquired = synchronized(state) {
                    // Dequeue transfers ownership, even if cancellation beats ready.complete().
                    !userQueue.remove(waiter) && !backgroundQueue.remove(waiter)
                }
                waiter.outcome.completeExceptionally(cancelled)
                if (acquired) release()
                throw cancelled
            }
        }
        return try {
            val value = block()
            waiter?.outcome?.complete(value)
            value
        } catch (error: Throwable) {
            waiter?.outcome?.completeExceptionally(error)
            throw error
        } finally {
            release()
        }
    }

    private fun release() {
        while (true) {
            val next = synchronized(state) {
                val candidate = if (userQueue.isNotEmpty()) userQueue.removeFirst()
                else if (backgroundQueue.isNotEmpty()) backgroundQueue.removeFirst()
                else {
                    locked = false
                    return
                }
                candidate
            }
            if (next.ready.complete(true)) return
        }
    }
}

private class HoldingLock(val owner: Any) : AbstractCoroutineContextElement(HoldingLock) {
    companion object Key : CoroutineContext.Key<HoldingLock>
}

/**
 * What the computer says of a message, never both.
 *
 * @property notice it was not sent, or nothing was started.
 * @property told it was taken, and this is what comes of it.
 */
data class SendResult(val session: String?, val notice: String? = null, val told: String? = null)

/** Identifies a control across inspections. The target is opaque and session-scoped. */
data class ElementRef(val target: String, val label: String?, val role: String?)

fun UiElement.ref() = ElementRef(target, label, role)

sealed interface Intent {
    data class Click(val element: ElementRef, val review: CodeReview? = null) : Intent
    data class Scroll(val element: ElementRef, val lines: Int) : Intent
    data class ChoosePictureModel(val chat: String) : Intent
    class AttachPhoto(val chat: String, val jpeg: String) : Intent
    data class Type(val text: String) : Intent
    data class Key(val key: String) : Intent
}

data class Delivered(val before: InspectResult, val next: String?)

/** Find the same control in a fresh inspection, or null if it moved or vanished. */
fun resolveElement(element: ElementRef, snapshot: InspectResult): UiElement? {
    snapshot.elements.firstOrNull { it.target == element.target }?.let { return it }
    // Targets are discarded on reconnect; fall back to a unique labelled match.
    if (element.label == null) return null
    val matches = snapshot.elements.filter { it.label == element.label && it.role == element.role && it.visible }
    return matches.singleOrNull()
}

fun sanitizePhoneName(name: String): String {
    // Untrusted display text on the desktop: no control characters, at most 80 UTF-8 bytes.
    var clean = name.replace(Regex("[\\u0000-\\u001f\\u007f-\\u009f]"), "").trim()
    while (utf8Length(clean) > MAX_PHONE_NAME_BYTES) clean = clean.dropLast(1)
    return clean.ifEmpty { "My phone" }
}

private class Session(val connection: DesktopConnection, val generation: String, val nonce: String, var next: Int, val features: Set<String>)

/**
 * The address to dial next time, given the one just dialled and the one the computer
 * reported in its Hello reply. The key is pinned: a reply naming any other key is ignored,
 * so only the paired computer can move itself. A reply with no relay keeps the saved one
 * (the computer may be between relays for a moment), and the computer's own relay stays
 * the hint when it runs one.
 */
fun followed(saved: PeerAddress, reported: PeerAddress?): PeerAddress {
    if (reported == null || reported.device != saved.device) return saved
    return PeerAddress(saved.device, reported.relay ?: saved.relay, reported.addrs)
}

class RemoteClient(
    private val transport: PhoneTransport,
    private var desktop: PeerAddress?,
    private val onReady: ((RemoteClient, String?) -> Unit)? = null,
    private val ownsTransport: Boolean = true,
) {
    private var session: Session? = null

    /** The last whole view the computer sent, kept while it keeps answering "unchanged". */
    private var held: InspectResult? = null
    private var heldInSession = false
    private val lock = PriorityLock()
    private var closed = false
    private var recordsGeneration: String? = null
    private var recordsKnown = false
    private var boardsGeneration: String? = null
    private var boardsKnown = false
    private var atomicSendGeneration: String? = null
    private var atomicSendKnown = false

    @Volatile
    var lastInspectUnchanged: Boolean = false
        private set

    /** Stands for the last look at the computer. Two that waited for the same look find the same one here. */
    var lastLook = Any()
        private set

    private suspend fun <T> withClientLock(
        priority: Priority = Priority.User,
        key: String? = null,
        block: suspend () -> T,
    ): T {
        if (currentCoroutineContext()[HoldingLock]?.owner === this) return block()
        return lock.withLockJoining(priority, key) {
            withContext(HoldingLock(this)) { block() }
        }
    }

    /** Run a multi-step flow (such as legacy fallback typing) under one User-priority turn. */
    internal suspend fun <T> withUserPriority(block: suspend () -> T): T =
        withClientLock(Priority.User, null, block)

    /**
     * A computer too old to say its window is closed refuses a look at it exactly as it
     * refuses a phone whose access was switched off. Once its agents were seen to answer all
     * the same, such a refusal no longer ends the session, so the phone does not connect
     * afresh for every look. A refusal of anything else, or a look that works, clears this.
     */
    private var windowShut = false

    /** The agents answered right after a look at the window was refused: only the window is closed. */
    fun sawWindowClosed() {
        windowShut = true
    }

    /** Learned per activation; an updated computer gets another chance after Hello. */
    val readsRecords: Boolean? get() {
        val generation = session?.generation ?: recordsGeneration ?: return null
        return recordsKnown.takeIf { recordsGeneration == generation }
    }

    /** Learned per activation; an updated computer gets another chance after Hello. */
    val supportsAtomicSend: Boolean? get() {
        val generation = session?.generation ?: atomicSendGeneration ?: return null
        return atomicSendKnown.takeIf { atomicSendGeneration == generation }
    }

    val connected: Boolean get() = session?.connection?.isClosed() == false

    /** What the computer said at the last Hello that it answers; null before the first one. */
    @Volatile
    var features: Set<String>? = null
        private set

    /** Where the computer was at the last Hello. Save it: the next dial starts from here. */
    val address: PeerAddress? get() = desktop

    /** How the current session reaches the desktop, or null when not connected. */
    val route: Route? get() = if (connected) session?.connection?.route() else null

    /**
     * Pair with a scanned invitation. Tries Hello first so a lost Paired reply can be
     * recovered without a new QR. Returns the address to persist on success.
     */
    suspend fun pair(ticket: PairingTicket, name: String): Outcome<PeerAddress> = withClientLock(Priority.User) {
        disconnect()
        val connection = when (val connected = connect(ticket.address)) {
            is Outcome.Failed -> return@withClientLock connected
            is Outcome.Ok -> connected.value
        }
        try {
            val hello = exchange(connection, RemoteOperation.Hello)
            val pair = RemoteOperation.Pair(ticket.secret, sanitizePhoneName(name))
            val response: RemoteResponse = when {
                hello is RemoteResponse.Ready && hello.version == PROTOCOL_VERSION -> {
                    // Already paired (this phone forgot the computer, or a `paired` reply was lost).
                    // Still hand over the code so the desktop closes it instead of pausing control
                    // until it expires. Hello already proved access, so any refusal is ignored.
                    exchange(connection, pair)
                    RemoteResponse.Paired
                }
                hello is RemoteResponse.Error && hello.code == ErrorCode.NotPaired ->
                    exchange(connection, pair) ?: return@withClientLock fail(
                        ErrorCode.OutcomeUnknown,
                        "The pairing reply was lost. Scan again: Sovra checks first whether this phone is already paired.",
                    )
                hello is RemoteResponse.Error -> return@withClientLock fail(hello.code, hello.message)
                hello == null -> return@withClientLock fail(ErrorCode.OutcomeUnknown, "Your computer did not answer. Try again when it is reachable.")
                else -> return@withClientLock fail(ErrorCode.UnsupportedVersion, "Your computer runs a different Sovra version. Update both apps.")
            }
            when (response) {
                RemoteResponse.Paired -> {
                    desktop = ticket.address
                    ok(ticket.address)
                }
                is RemoteResponse.Error -> fail(response.code, response.message)
                else -> fail(ErrorCode.UnsupportedVersion, "Your computer answered pairing unexpectedly.")
            }
        } finally {
            connection.close()
        }
    }

    /** Settings may have closed the live session. No need to claim control with Hello. */
    suspend fun disconnectPhone(): Boolean = withClientLock(Priority.User) {
        if (session?.connection?.wasRevoked() == true) return@withClientLock true
        val address = desktop ?: return@withClientLock false
        val connection = when (val result = connect(address)) {
            is Outcome.Ok -> result.value
            is Outcome.Failed -> return@withClientLock false
        }
        try {
            val reply = exchange(connection, RemoteOperation.Disconnect)
            connection.wasRevoked() || (reply is RemoteResponse.Error && reply.code == ErrorCode.NotPaired)
        } finally {
            connection.close()
        }
    }

    suspend fun inspect(): Outcome<InspectResult> = withClientLock(Priority.Background, "inspect") { inspectLocked() }

    suspend fun workspaceSkills(): Outcome<List<Skill>> = withClientLock(Priority.Background, "skills") {
        when (val result = dataLocked(DataQuery.Skills)) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseWorkspaceSkills(result.value)?.let(::ok) ?: fail(ErrorCode.InvalidRequest, "Your computer sent unreadable skills.")
        }
    }

    /** Read names only when the person opens Groups help on a supporting desktop. */
    suspend fun groupSummary(): String? {
        val response = readRecord(buildJsonObject { put("kind", "groups") }) as? Outcome.Ok ?: return null
        val summary = (response.value as? JsonObject)?.get("summary") as? JsonPrimitive ?: return null
        return summary.takeIf { it.isString }?.content?.takeIf(String::isNotBlank)
    }

    /** Current setup status for one skill's helper or connector. Safe to retry on reconnect. */
    suspend fun connectorStatus(connector: String, skill: String): Outcome<ConnectorSetup> = withClientLock(Priority.User) {
        connectorLocked(connector, skill, install = false)
    }

    /** Read and act under the same lock. A reopened card may still show an old Install button. */
    suspend fun installConnector(connector: String, skill: String): Outcome<ConnectorSetup> = withClientLock(Priority.User) {
        val fresh = connectorLocked(connector, skill, install = false)
        if (fresh is Outcome.Failed) return@withClientLock fresh
        val setup = (fresh as Outcome.Ok).value
        if (setup.ready || setup.phase == ConnectorPhase.Connected ||
            setup.phase == ConnectorPhase.Installing || !setup.canInstallInChat
        ) return@withClientLock fresh
        // Status is a record read and can succeed after the window closes. The
        // install record has no revision field. Require a current view from the
        // same connection here and never carry this tap across a reconnect.
        val checkedSession = session
        val view = inspectLocked()
        if (view is Outcome.Failed) return@withClientLock view
        if (checkedSession == null || session !== checkedSession || (view as Outcome.Ok).value.revision.isBlank()) {
            return@withClientLock fail(ErrorCode.StaleSession, "The connection changed. Check setup again.")
        }
        connectorLocked(connector, skill, install = true)
    }

    private suspend fun connectorLocked(connector: String, skill: String, install: Boolean): Outcome<ConnectorSetup> {
        if (!isValidId(connector) || !isValidId(skill)) {
            return fail(ErrorCode.InvalidRequest, "This connector setup is not available.")
        }
        val query = if (install) installConnectorQuery(connector, skill) else connectorStatusQuery(connector, skill)
        val result = sendLocked(read = !install) { RemoteOperation.Data(it.generation, it.nonce, it.next, query) }
        return when (result) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseConnectorResponse(result.value)
                ?.takeIf { it.id == connector && it.skill == skill }
                ?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Your computer sent an unexpected setup status. Check again.")
        }
    }

    private suspend fun readRecord(
        query: JsonObject,
        priority: Priority = Priority.User,
        key: String? = null,
    ): Outcome<JsonElement> = withClientLock(priority, key) {
        val kind = query.textField("kind")
        sendLocked(
            kind != "approval" &&
                kind != "install_connector" &&
                kind != "group_mutate" &&
                kind != "project_board_mutate" &&
                kind != "knowledge_change" &&
                kind != "connection_change",
        ) {
            RemoteOperation.Data(it.generation, it.nonce, it.next, query)
        }
    }

    internal suspend fun connections(): Outcome<ConnectionsHome> =
        when (val result = readRecord(connectionsHomeQuery())) {
            is Outcome.Failed -> if (isUnsupportedConnectionsError(result, isHomeRead = true)) {
                fail(result.code, "Update Sovra on your computer to manage connections here.")
            } else result
            is Outcome.Ok -> parseConnectionsHome(result.value)?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Couldn’t read your connections. Update Sovra on both devices and try again.")
        }

    internal suspend fun connectionsSearch(query: String): Outcome<ConnectionsSearchResult> {
        validateConnectionSearchQuery(query)?.let { return fail(ErrorCode.InvalidRequest, it) }
        return when (val result = readRecord(connectionsSearchQuery(query))) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseConnectionsSearch(result.value)?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Couldn’t read connection search results. Update Sovra on both devices and try again.")
        }
    }

    internal suspend fun connectionDetail(connection: String): Outcome<ConnectionDetail> {
        if (connection !in CONNECTION_KINDS) {
            return fail(ErrorCode.InvalidRequest, "That connection is not available on this phone.")
        }
        return when (val result = readRecord(connectionDetailQuery(connection))) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseConnectionDetail(result.value)?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Couldn’t read this connection. Update Sovra on both devices and try again.")
        }
    }

    /** Connection mutations never auto-reconnect and are never replayed. */
    internal suspend fun connectionChange(change: ConnectionChange): Outcome<ConnectionChangeResult> {
        change.validate()?.let { return fail(ErrorCode.InvalidRequest, it) }
        return when (val result = readRecord(connectionChangeQuery(change))) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseConnectionChangeResult(result.value)?.let(::ok)
                ?: fail(ErrorCode.OutcomeUnknown, "Couldn’t confirm this change. Refresh to check before trying again.")
        }
    }

    internal suspend fun groupsOverview(): Outcome<GroupsOverview> =
        when (val result = readRecord(groupsOverviewQuery())) {
            is Outcome.Failed -> if (result.code == ErrorCode.InvalidRequest) {
                fail(result.code, "Update Sovra on your computer to use Groups.")
            } else result
            is Outcome.Ok -> parseGroupsOverview(result.value)?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Couldn’t read your groups. Update Sovra on both devices and try again.")
        }

    internal suspend fun groupDetail(
        group: String,
        filter: String = "all",
        limit: Int = 20,
        before: Int? = null,
    ): Outcome<GroupDetail> {
        if (!isHex32(group) || filter !in GROUP_FILTERS || limit !in 1..MAX_DATA_PAGE || (before != null && before < 0)) {
            return fail(ErrorCode.InvalidRequest, "Open the group again and try once more.")
        }
        return when (val result = readRecord(groupDetailQuery(group, filter, limit, before))) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseGroupDetail(result.value, group)?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Couldn’t read this group. Update Sovra on both devices and try again.")
        }
    }

    /** Group mutations never auto-reconnect and are never replayed. */
    internal suspend fun groupMutate(action: PhoneGroupAction): Outcome<GroupMutateResult> {
        action.validate()?.let { return fail(ErrorCode.InvalidRequest, it) }
        return when (val result = readRecord(groupMutateQuery(action))) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseGroupMutateResult(result.value)?.let(::ok)
                ?: fail(ErrorCode.OutcomeUnknown, "Couldn’t confirm this group update. Refresh to check before trying again.")
        }
    }

    internal suspend fun groupFileChunk(group: String, op: String, offset: Long): Outcome<GroupFileChunk> {
        if (!isHex32(group) || !isHex32(op) || offset < 0L || offset > MAX_GROUP_SHARED_FILE_BYTES) {
            return fail(ErrorCode.InvalidRequest, "That shared file reference is not valid.")
        }
        return when (val result = readRecord(groupFileChunkQuery(group, op, offset))) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseGroupFileChunk(result.value, op, offset)?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "The shared file transfer could not be verified.")
        }
    }

    internal suspend fun downloadGroupFile(
        group: String,
        op: String,
        maxBytes: Long = MAX_GROUP_DOWNLOAD_BYTES,
    ): Outcome<Pair<String, ByteArray>> {
        val bytes = java.io.ByteArrayOutputStream()
        var fileName: String? = null
        while (true) {
            val chunk = when (val result = groupFileChunk(group, op, bytes.size().toLong())) {
                is Outcome.Failed -> return result
                is Outcome.Ok -> result.value
            }
            if (fileName != null && fileName != chunk.name) {
                return fail(ErrorCode.InvalidRequest, "The shared file transfer could not be verified.")
            }
            if (bytes.size().toLong() + chunk.data.size.toLong() > maxBytes) {
                return fail(ErrorCode.InvalidRequest, "This file is too large to open on your phone.")
            }
            fileName = chunk.name
            bytes.write(chunk.data)
            if (chunk.next == null) return ok(chunk.name to bytes.toByteArray())
            if (chunk.data.isEmpty() || chunk.next != bytes.size().toLong()) {
                return fail(ErrorCode.InvalidRequest, "The shared file transfer was incomplete.")
            }
        }
    }

    private fun unreadableLibrary() = fail(ErrorCode.InvalidRequest, "Couldn’t read this part of the library. Update Sovra on both devices and try again.")

    internal suspend fun library(query: LibraryQuery): Outcome<LibraryPage> = withClientLock(Priority.User) {
        libraryLocked(query)
    }

    private suspend fun libraryLocked(query: LibraryQuery): Outcome<LibraryPage> {
        if (query.offset < 0 || query.search.codePointCount(0, query.search.length) > 128 ||
            query.search.any(Char::isISOControl) || query.project?.let { !validProjectId(it) } == true) return unreadableLibrary()
        return when (val result = sendLocked(true) { RemoteOperation.Data(it.generation, it.nonce, it.next, query.json()) }) {
            is Outcome.Ok -> libraryPage(result.value, query)?.let(::ok) ?: unreadableLibrary()
            is Outcome.Failed -> if (result.code == ErrorCode.InvalidRequest && result.message == LEGACY_DECODE_ERROR) {
                // A version that cannot decode this query hasn't consumed its sequence.
                disconnect()
                fail(result.code, "Update Sovra on your computer to browse your project library here.")
            } else result
        }
    }

    /** [Priority.Background] for a glimpse nobody asked for: it waits for everything the person does. */
    internal suspend fun libraryItem(item: LibraryItem, offset: Long, scope: String? = null, priority: Priority = Priority.User): Outcome<LibraryText> {
        val query = item.reader(offset, scope) ?: return fail(ErrorCode.InvalidRequest, "Open this item on your computer.")
        return when (val result = readRecord(query, priority)) {
            is Outcome.Ok -> libraryText(result.value, offset)?.let(::ok) ?: unreadableLibrary()
            is Outcome.Failed -> result
        }
    }

    /** Re-read the exact page the person reviewed under the lock. Never substitute a newer revision. */
    internal suspend fun linkWork(
        page: LibraryQuery, item: LibraryItem, project: LibraryProject, linked: Boolean,
    ): Outcome<Unit> = withClientLock(Priority.User) {
        val changed = fail(ErrorCode.StaleObservation, "The project or saved work changed. Refresh and review it again.")
        val query = item.link(project, linked) ?: return@withClientLock changed
        when (val fresh = libraryLocked(page)) {
            is Outcome.Failed -> return@withClientLock fresh
            is Outcome.Ok -> if (item !in fresh.value.items || project !in fresh.value.projects) return@withClientLock changed
        }
        val checked = session
        val view = inspectLocked()
        if (view is Outcome.Failed) return@withClientLock view
        if (session !== checked || (view as Outcome.Ok).value.revision.isBlank()) return@withClientLock changed
        when (val result = sendLocked(false) { RemoteOperation.Data(it.generation, it.nonce, it.next, query) }) {
            is Outcome.Failed -> result
            is Outcome.Ok -> {
                val row = result.value as? JsonObject
                if (row?.textField("project") == project.id && row.textField("id") == item.id &&
                    row.flag("linked") == linked && (row.numberField("revision") ?: 0) > project.revision
                ) ok(Unit) else fail(ErrorCode.OutcomeUnknown, "Check the project before changing the link again.")
            }
        }
    }

    internal suspend fun projectChats(project: String): Outcome<ChatList> {
        if (!validProjectId(project)) return unreadableLibrary()
        val query = projectChatsQuery(project)
        return when (val result = readRecord(query)) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseChats(result.value)?.takeIf { it.chats.all { chat -> chat.project == project } }
                ?.let(::ok) ?: unreadableLibrary()
        }
    }

    internal suspend fun openProjectChat(project: String, chat: String?): Outcome<String> = withClientLock(Priority.User) {
        var lastError: Outcome.Failed? = null
        repeat(MAX_STALE_RETRIES) {
            val view = when (val read = inspectLocked()) {
                is Outcome.Failed -> return@withClientLock read
                is Outcome.Ok -> read.value
            }
            when (val result = controlLocked(UiRequest.OpenProjectChat(project, chat), view.revision)) {
                is Outcome.Failed -> {
                    if (result.code == ErrorCode.StaleObservation) {
                        lastError = result
                        return@repeat
                    }
                    return@withClientLock result
                }
                is Outcome.Ok -> {
                    heldInSession = false
                    val row = result.value as? JsonObject
                    val id = row?.textField("chat_session")?.takeIf(::isValidId)
                    return@withClientLock if (id != null && (chat == null || id == chat) && row.textField("project") == project) {
                        ok(id)
                    } else {
                        fail(ErrorCode.OutcomeUnknown, "Check your project chats before opening another one.")
                    }
                }
            }
        }
        lastError ?: fail(ErrorCode.StaleObservation, "The window kept changing. Try again.")
    }

    private fun unreadableBoards() =
        fail(ErrorCode.InvalidRequest, "Couldn’t read this project’s boards. Update Sovra on both devices and try again.")

    /** Learned per activation; an updated computer gets another chance after Hello. */
    internal val readsBoards: Boolean? get() {
        val generation = session?.generation ?: boardsGeneration ?: return null
        return boardsKnown.takeIf { boardsGeneration == generation }
    }

    private fun rememberBoards(known: Boolean) {
        boardsGeneration = session?.generation ?: return
        boardsKnown = known
    }

    internal suspend fun projectBoards(project: String): Outcome<ProjectBoardsSnapshot> = withClientLock(Priority.User) {
        if (!validProjectId(project)) return@withClientLock unreadableBoards()
        if (readsBoards == false) return@withClientLock fail(ErrorCode.InvalidRequest, BOARDS_UNSUPPORTED)
        when (val result = readRecord(projectBoardsQuery(project))) {
            is Outcome.Failed -> if (result.code == ErrorCode.InvalidRequest && result.message == LEGACY_DECODE_ERROR) {
                rememberBoards(false)
                // A version that cannot decode this query hasn't consumed its sequence.
                disconnect()
                fail(result.code, BOARDS_UNSUPPORTED)
            } else result
            is Outcome.Ok -> {
                rememberBoards(true)
                parseProjectBoards(result.value, project)?.let(::ok) ?: unreadableBoards()
            }
        }
    }

    /** Board mutations never auto-reconnect and are never replayed. */
    internal suspend fun mutateProjectBoard(project: String, action: BoardAction): Outcome<ProjectBoardsSnapshot> {
        if (!validProjectId(project)) return unreadableBoards()
        action.validate()?.let { return fail(ErrorCode.InvalidRequest, it) }
        return when (val result = readRecord(projectBoardMutateQuery(project, action))) {
            is Outcome.Failed -> if (result.code == ErrorCode.InvalidRequest && result.message == LEGACY_DECODE_ERROR) {
                fail(result.code, BOARDS_UNSUPPORTED)
            } else result
            is Outcome.Ok -> parseProjectBoards(result.value, project)?.let(::ok)
                ?: fail(ErrorCode.OutcomeUnknown, "Couldn’t confirm this change. Refresh to check before trying again.")
        }
    }

    private fun unreadableKnowledge() =
        fail(ErrorCode.InvalidRequest, "Couldn’t read what your computer sent. Try again, or update Sovra on your computer.")

    /**
     * One look at what Sovra knows. It changes nothing, so it may be asked again at any time.
     *
     * @param known whether only a computer that does not know the question refuses it.
     */
    private suspend fun <T : Any> knowledgeRead(
        query: JsonObject, priority: Priority, known: Boolean = false, parse: (JsonElement) -> T?,
    ): Outcome<T> = withClientLock(priority, if (priority == Priority.Background) "knowledge:$query" else null) {
        when (val result = readRecord(query, priority)) {
            is Outcome.Ok -> withContext(Dispatchers.Default) { parse(result.value) }?.let(::ok) ?: unreadableKnowledge()
            is Outcome.Failed -> {
                val undecoded = result.code == ErrorCode.InvalidRequest && result.message == LEGACY_DECODE_ERROR
                // A version that cannot decode this query hasn't consumed its sequence.
                if (undecoded) disconnect()
                if (undecoded || known && result.code == ErrorCode.InvalidRequest) fail(result.code, KNOWLEDGE_UNSUPPORTED) else result
            }
        }
    }

    /** The home page of Knowledge. There is nothing in the question to refuse, but to an older computer. */
    internal suspend fun knowledge(priority: Priority = Priority.User): Outcome<KnowledgeHome> =
        knowledgeRead(knowledgeQuery(), priority, known = true, ::parseKnowledgeHome)

    internal suspend fun knowledgeList(query: KnowledgeListQuery, priority: Priority = Priority.User): Outcome<KnowledgePage> =
        knowledgeRead(query.json(), priority) { parseKnowledgePage(it, query) }

    internal suspend fun knowledgeItem(ref: KnowledgeRef, priority: Priority = Priority.User): Outcome<KnowledgeItem> =
        if (!ref.part.opens || !knowledgeId(ref.id)) unreadableKnowledge()
        else knowledgeRead(knowledgeItemQuery(ref), priority) { parseKnowledgeItem(it, ref) }

    /** @param words as [knowledgeWords] leaves them. */
    internal suspend fun knowledgeSearch(words: String, priority: Priority = Priority.User): Outcome<KnowledgeFound> =
        if (words.isEmpty()) unreadableKnowledge() else knowledgeRead(knowledgeSearchQuery(words), priority) { parseKnowledgeFound(it, words) }

    /**
     * Change one thing Sovra knows. It is sent once and never replayed, like every input. It names
     * what it is about and not a place on screen, so a fresh connection may be made first: until
     * the computer says Hello, nothing of it has left the phone.
     */
    internal suspend fun changeKnowledge(change: KnowledgeChange): Outcome<KnowledgeChanged> = withClientLock(Priority.User) {
        change.problem()?.let { return@withClientLock fail(ErrorCode.InvalidRequest, it) }
        if (session?.let { it.next > MAX_SESSION_REQUESTS || it.connection.isClosed() } == true) disconnect()
        if (session == null) {
            val hello = hello()
            if (hello is Outcome.Failed) return@withClientLock hello
        }
        when (val result = readRecord(knowledgeChangeQuery(change))) {
            is Outcome.Ok -> parseKnowledgeChanged(result.value)?.let(::ok) ?: fail(ErrorCode.OutcomeUnknown, KNOWLEDGE_UNCONFIRMED)
            is Outcome.Failed -> when {
                result.code == ErrorCode.OutcomeUnknown -> fail(result.code, KNOWLEDGE_UNCONFIRMED)
                // A version that cannot decode this has done nothing, and hasn't consumed its sequence.
                result.code == ErrorCode.InvalidRequest && result.message == LEGACY_DECODE_ERROR -> {
                    disconnect()
                    fail(result.code, KNOWLEDGE_UNSUPPORTED)
                }
                result.code == ErrorCode.StaleSession -> fail(result.code, "The phone had to connect again first, so nothing was changed. Try again.")
                else -> result
            }
        }
    }

    internal suspend fun meetingProjects(): Outcome<List<MeetingProject>> =
        when (val result = readRecord(buildJsonObject { put("kind", "meeting_projects") })) {
            is Outcome.Failed -> if (result.code == ErrorCode.InvalidRequest) {
                fail(result.code, "Update Sovra on your computer to use project meetings.")
            } else result
            is Outcome.Ok -> meetingProjects(result.value)?.let(::ok) ?: unreadableMeeting()
        }

    private fun unreadableMeeting() = fail(ErrorCode.InvalidRequest, "Couldn’t read the meeting details. Update Sovra on both devices and try again.")

    internal suspend fun meetings(project: String): Outcome<MeetingList> =
        when (val result = readRecord(meetingsQuery(project))) {
            is Outcome.Failed -> result
            is Outcome.Ok -> meetingList(result.value, project)?.let(::ok) ?: unreadableMeeting()
        }

    internal suspend fun meeting(project: String, id: String): Outcome<Meeting> =
        when (val result = readRecord(meetingsQuery(project, id))) {
            is Outcome.Failed -> result
            is Outcome.Ok -> meetingDetail(result.value, project, id)?.let(::ok) ?: unreadableMeeting()
        }

    /** Read and save in one session. An uncertain save is checked by ID, never sent again here. */
    internal suspend fun saveMeeting(draft: MeetingDraft): Outcome<Meeting> = withClientLock(Priority.User) {
        draft.problem()?.let { return@withClientLock fail(ErrorCode.InvalidRequest, it) }
        val list = when (val read = sendLocked(true) {
            RemoteOperation.Data(it.generation, it.nonce, it.next, meetingsQuery(draft.project))
        }) {
            is Outcome.Failed -> return@withClientLock read
            is Outcome.Ok -> meetingList(read.value, draft.project) ?: return@withClientLock unreadableMeeting()
        }
        val current = list.meetings.singleOrNull { it.id == draft.id }
        if ((current?.revision ?: 0L) != draft.revision) {
            return@withClientLock fail(ErrorCode.StaleObservation, "This meeting changed on your computer.")
        }
        when (val result = sendLocked(false) {
            RemoteOperation.Data(it.generation, it.nonce, it.next, draft.query())
        }) {
            is Outcome.Failed -> result
            is Outcome.Ok -> meetingDetail(result.value, draft.project, draft.id)
                ?.takeIf { it.summary.revision > draft.revision }?.let(::ok)
                ?: fail(ErrorCode.OutcomeUnknown, "Couldn’t confirm this save. Check the meeting before trying again.")
        }
    }

    /** Every coding agent on the computer. `invalid_request` from a Sovra that predates them. */
    suspend fun agents(): Outcome<AgentBoard> = when (val result = readRecord(agentsQuery(), Priority.Background, "agents")) {
        is Outcome.Failed -> result
        is Outcome.Ok -> parseAgents(result.value)?.let(::ok) ?: fail(ErrorCode.InvalidRequest, "Your computer sent an unreadable list of sessions.")
    }

    /** Folders inside `path`, or where the computer suggests to start. A refusal's message is for the person. */
    suspend fun folders(path: String?): Outcome<FolderListing> = when (val result = readRecord(foldersQuery(path))) {
        is Outcome.Failed -> result
        is Outcome.Ok -> parseFolders(result.value)?.let(::ok) ?: fail(ErrorCode.InvalidRequest, "Your computer sent an unreadable list of folders.")
    }

    suspend fun notifications(): Outcome<DesktopInbox> = when (val result = readRecord(notificationsQuery(), Priority.Background, "notifications")) {
        is Outcome.Failed -> result
        is Outcome.Ok -> parseNotifications(result.value)?.let(::ok) ?: fail(ErrorCode.InvalidRequest, "Your computer sent unreadable notifications.")
    }

    /**
     * Ask something of one agent. It is sent once and never replayed, like every input. It
     * names its agent and step and not a place on screen, so a fresh connection may be made
     * first: nothing seen in the old session has to still be true.
     */
    suspend fun agent(request: AgentRequest): Outcome<AgentReply> = withClientLock(Priority.User) {
        validateAgentRequest(request)?.let { return@withClientLock fail(ErrorCode.InvalidRequest, it) }
        if (session?.let { it.next > MAX_SESSION_REQUESTS || it.connection.isClosed() } == true) disconnect()
        if (session == null) {
            val hello = hello()
            if (hello is Outcome.Failed) return@withClientLock hello
        }
        when (val result = sendLocked(false) { RemoteOperation.Agent(it.generation, it.nonce, it.next, request) }) {
            is Outcome.Failed ->
                if (result.code == ErrorCode.OutcomeUnknown) fail(result.code, "The connection dropped before your computer replied. Look at the session before trying again.")
                else result
            is Outcome.Ok -> ok(AgentReply.from(result.value))
        }
    }

    /**
     * One question about workflows. It changes nothing, so it may be asked again at any time.
     *
     * @param view the view held of the same thing; the answer is then only "unchanged" when nothing moved.
     */
    suspend fun <T : Any> workflowRead(query: WorkflowQuery<T>, view: String? = null): Outcome<WorkflowRead<T>> =
        withClientLock(Priority.Background, "workflow:${query.key}:${view.orEmpty()}") {
            val result = sendLocked(true, WORKFLOWS_FEATURE) { RemoteOperation.Data(it.generation, it.nonce, it.next, query.toJson(view)) }
            when (result) {
                is Outcome.Failed -> result
                is Outcome.Ok -> withContext(Dispatchers.Default) { readWorkflowAnswer(result.value, view, query.parse) }?.let(::ok)
                    ?: fail(ErrorCode.InvalidRequest, "Your computer sent something this app can’t show. Update Sovra on your computer and on this phone.")
            }
        }

    /**
     * Send one press about workflows. It is sent once: what comes back says whether it was
     * answered, whether nothing was done, or whether nobody can say. Only then may the person
     * send the same press again. Like an agent request it names what it is about and not a
     * place on screen, so a fresh connection may be made first.
     */
    suspend fun workflow(press: String, request: WorkflowRequest): PressResult = withClientLock(Priority.User) {
        validateWorkflowRequest(request)?.let { return@withClientLock PressResult.NothingDone(ErrorCode.InvalidRequest, it) }
        if (utf8Length(request.toJson().toString()) > MAX_REQUEST_BYTES - 1024) {
            return@withClientLock PressResult.NothingDone(ErrorCode.InvalidRequest, "That is too long to send in one go.")
        }
        if (session?.let { it.next > MAX_SESSION_REQUESTS || it.connection.isClosed() } == true) disconnect()
        if (session == null) {
            // Until the computer says Hello nothing of the press has left the phone.
            val hello = hello()
            if (hello is Outcome.Failed) return@withClientLock PressResult.NothingDone(hello.code, hello.message)
        }
        when (val result = sendLocked(false, WORKFLOWS_FEATURE) { RemoteOperation.Workflow(it.generation, it.nonce, it.next, press, request) }) {
            is Outcome.Failed -> pressFailed(result)
            is Outcome.Ok -> parseWorkflowOutcome(result.value, press)?.let(PressResult::Answered)
                ?: PressResult.NoAnswer("Your computer sent an answer this app can’t read.")
        }
    }

    /** Every page includes approvals, so the same read can recover clipped replies. */
    suspend fun messages(
        chat: String,
        view: InspectResult? = null,
        held: ChatUpdate? = null,
        includeResearch: Boolean = false,
    ): Outcome<ChatUpdate> {
        if (!isValidId(chat)) return fail(ErrorCode.InvalidRequest, "Pick a chat from the list first.")
        val query = chatUpdateQuery(chat, view, held.takeIf { features?.contains(WORKFLOWS_FEATURE) == true }, includeResearch)
        val key = "messages:${query.before}:${query.limit}:$chat"
        return when (val result = readRecord(query.toJson(), Priority.Background, key)) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseChatUpdate(chat, result.value)?.keeping(held)?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Your computer sent an unreadable chat.")
        }
    }

    /** The newest messages of a chat while its window is closed: only for a plan that waits in it. */
    suspend fun plansIn(chat: String): Outcome<ChatUpdate> {
        if (!isValidId(chat)) return fail(ErrorCode.InvalidRequest, "Pick a chat from the list first.")
        return when (val result = readRecord(DataQuery.Messages(chat, limit = PLAN_PAGE).toJson(), Priority.Background, "plans:$chat")) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseChatUpdate(chat, result.value)?.let(::ok) ?: fail(ErrorCode.InvalidRequest, "Your computer sent an unreadable chat.")
        }
    }

    /** What the person said among the newest messages of a chat, oldest first. */
    internal suspend fun newestSaid(chat: String, priority: Priority = Priority.User): Outcome<NewestSaid> {
        if (!isValidId(chat)) return fail(ErrorCode.InvalidRequest, "Pick a chat from the list first.")
        return when (val result = readRecord(DataQuery.Messages(chat, limit = PLAN_PAGE).toJson(), priority, "said:$chat")) {
            is Outcome.Failed -> result
            is Outcome.Ok -> {
                val page = result.value as? JsonObject
                val rows = page?.get("messages") as? JsonArray
                    ?: return fail(ErrorCode.InvalidRequest, "Your computer sent an unreadable chat.")
                val said = rows.filterIsInstance<JsonObject>().filter { it.textField("from") == "you" }.map { Said(it.textField("id").orEmpty(), it.textField("text").orEmpty()) }
                ok(NewestSaid(said, fromTheStart = page["before"] == kotlinx.serialization.json.JsonNull))
            }
        }
    }

    /** Answer one waiting card. True only when that card was still waiting and offered the choice. */
    suspend fun answerApproval(chat: String, id: String, choice: String): Outcome<Boolean> {
        if (!isValidId(chat) || !isValidId(id)) return fail(ErrorCode.InvalidRequest, "Pick a chat from the list first.")
        if (choice != CHOICE_ALLOW_ONCE && choice != CHOICE_ALWAYS_ALLOW && choice != CHOICE_DENY) {
            return fail(ErrorCode.InvalidRequest, "That choice is not on this card.")
        }
        return when (val result = readRecord(approvalQuery(chat, id, choice), Priority.User)) {
            is Outcome.Failed -> result
            is Outcome.Ok -> (result.value as? JsonObject)?.get("applied").let { it as? JsonPrimitive }?.booleanOrNull?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Your computer sent an unreadable answer.")
        }
    }

    suspend fun outputs(chat: String): Outcome<List<SavedOutput>> {
        val result = readRecord(buildJsonObject { put("kind", "outputs"); put("chat", chat) })
        return when (result) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseOutputs(result.value)?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Your computer sent an unreadable result list.")
        }
    }

    suspend fun fetchAttachment(chat: String, file: ChatAttachment, thumbnail: Boolean = false): Outcome<Pair<String, ByteArray>> {
        val bytes = java.io.ByteArrayOutputStream()
        var fileName: String? = null
        while (true) {
            val result = readRecord(buildJsonObject {
                put("kind", "attachment")
                put("chat", chat)
                put("id", file.id)
                put("offset", bytes.size())
                if (thumbnail) put("thumbnail", true)
            })
            val row = when (result) {
                is Outcome.Failed -> return result
                is Outcome.Ok -> result.value as? JsonObject
            }
            val name = row?.textField("name")
            val part = row?.textField("data")?.takeIf { it.length <= 65536 }?.let {
                try { java.util.Base64.getDecoder().decode(it) } catch (_: IllegalArgumentException) { null }
            }
            if (name.isNullOrEmpty() || fileName != null && fileName != name || part == null ||
                row.textField("id") != file.id || row.numberField("offset") != bytes.size().toLong() ||
                bytes.size() + part.size > (if (thumbnail) 256 * 1024 else 20 * 1024 * 1024)) {
                return fail(ErrorCode.InvalidRequest, "The file transfer could not be verified.")
            }
            fileName = name
            bytes.write(part)
            if (row["next"] == kotlinx.serialization.json.JsonNull) return ok(name to bytes.toByteArray())
            if (part.isEmpty() || row.numberField("next") != bytes.size().toLong()) {
                return fail(ErrorCode.InvalidRequest, "The file transfer was incomplete.")
            }
        }
    }

    suspend fun fetchOutput(chat: String, item: SavedOutput): Outcome<ByteArray> {
        val bytes = java.io.ByteArrayOutputStream()
        while (true) {
            val result = readRecord(buildJsonObject {
                put("kind", "output")
                put("chat", chat)
                put("id", item.id)
                put("updated_at_ms", item.version)
                put("offset", bytes.size())
            })
            val row = when (result) {
                is Outcome.Failed -> return result
                is Outcome.Ok -> result.value as? JsonObject
            }
            val chunk = row?.textField("text")?.toByteArray(Charsets.UTF_8)
            if (chunk == null || chunk.size > 65536 || bytes.size() + chunk.size > 32 * 1024 * 1024 ||
                row.textField("id") != item.id || row.numberField("updated_at_ms") != item.version ||
                row.numberField("offset") != bytes.size().toLong()
            ) return fail(ErrorCode.InvalidRequest, "This result could not be opened on your phone.")
            bytes.write(chunk)
            if (row["next"] == kotlinx.serialization.json.JsonNull) return ok(bytes.toByteArray())
            if (chunk.isEmpty() || row.numberField("next") != bytes.size().toLong()) {
                return fail(ErrorCode.InvalidRequest, "Your computer sent an incomplete result.")
            }
        }
    }

    /**
     * Stream a media item (recording, artifact, project source, or attachment) in 512 KiB
     * chunks directly to [writeChunk], reporting `(downloaded, total)` progress and honoring
     * coroutine cancellation between chunks.
     */
    suspend fun fetchMedia(
        source: ChatMediaSource,
        thumbnail: Boolean = false,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
        writeChunk: (ByteArray) -> Unit,
    ): Outcome<MediaMeta> {
        val maxBytes = if (thumbnail) MAX_MEDIA_THUMBNAIL_BYTES else MAX_MEDIA_FULL_BYTES
        var offset = 0L
        var meta: MediaMeta? = null
        while (true) {
            currentCoroutineContext().ensureActive()
            if (offset > Int.MAX_VALUE) {
                return fail(ErrorCode.InvalidRequest, "This media file is too large to open on your phone.")
            }
            val query = DataQuery.Media(source, offset = offset.toInt(), thumbnail = thumbnail)
            validateDataQuery(query)?.let { return fail(ErrorCode.InvalidRequest, it) }
            val result = readRecord(query.toJson(), Priority.User)
            val row = when (result) {
                is Outcome.Failed -> {
                    val msg = result.message
                    val looksUnsupported = result.code == ErrorCode.InvalidRequest && (
                        msg.equals(LEGACY_DECODE_ERROR, ignoreCase = true) ||
                            msg.contains("unknown variant", ignoreCase = true) ||
                            msg.contains("unknown data", ignoreCase = true) ||
                            msg.contains("unknown kind", ignoreCase = true) ||
                            msg.contains("unsupported query", ignoreCase = true)
                        )
                    return if (looksUnsupported) {
                        fail(ErrorCode.InvalidRequest, "Update Sovra on your computer to open this media on your phone.")
                    } else result
                }
                is Outcome.Ok -> parseMediaChunk(result.value)
                    ?: return fail(ErrorCode.InvalidRequest, "The media transfer could not be verified.")
            }
            if (row.sourceKind != source.sourceKind ||
                row.id != source.itemId ||
                row.offset != offset ||
                row.totalBytes > maxBytes ||
                row.dataBase64.length > MAX_MEDIA_CHUNK_BASE64_CHARS
            ) {
                return fail(ErrorCode.InvalidRequest, "The media transfer could not be verified.")
            }
            val part = try {
                java.util.Base64.getDecoder().decode(row.dataBase64)
            } catch (_: IllegalArgumentException) {
                return fail(ErrorCode.InvalidRequest, "The media transfer was corrupted.")
            }
            if (offset + part.size > maxBytes) {
                return fail(ErrorCode.InvalidRequest, "This media file is too large to open on your phone.")
            }
            val currentMeta = meta
            if (currentMeta != null && (currentMeta.fileName != row.fileName || currentMeta.totalBytes != row.totalBytes)) {
                return fail(ErrorCode.InvalidRequest, "This file changed while downloading. Try again.")
            }
            val resolvedMeta = currentMeta ?: MediaMeta(
                sourceKind = row.sourceKind,
                id = row.id,
                fileName = row.fileName,
                mime = row.mime,
                mediaKind = row.mediaKind,
                totalBytes = row.totalBytes,
                durationMs = row.durationMs,
            ).also { meta = it }
            if (part.isNotEmpty()) {
                writeChunk(part)
                offset += part.size
            }
            onProgress(offset, resolvedMeta.totalBytes)
            val next = row.next
            if (next == null) {
                if (resolvedMeta.totalBytes > 0L && offset != resolvedMeta.totalBytes) {
                    return fail(ErrorCode.InvalidRequest, "The media transfer was incomplete.")
                }
                return ok(resolvedMeta)
            }
            if (part.isEmpty() || next != offset) {
                return fail(ErrorCode.InvalidRequest, "The media transfer was incomplete.")
            }
        }
    }

    suspend fun library(project: String? = null, query: String? = null, offset: Int = 0): Outcome<List<MediaLibraryRow>> {
        val dataQuery = DataQuery.Library(project, query, offset)
        validateDataQuery(dataQuery)?.let { return fail(ErrorCode.InvalidRequest, it) }
        return when (val result = readRecord(dataQuery.toJson(), Priority.Background, "library:$project:$query:$offset")) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseLibraryItems(result.value)?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Your computer sent an unreadable library.")
        }
    }

    suspend fun chats(limit: Int? = null): Outcome<ChatList> = withClientLock(Priority.Background, "chats:$limit") {
        val query = DataQuery.Chats(limit)
        validateDataQuery(query)?.let { return@withClientLock fail(ErrorCode.InvalidRequest, it) }
        when (val result = dataLocked(query)) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseChats(result.value)?.let { list ->
                // An older computer can include project records in the general list.
                val personal = list.chats.filter { it.project == null }
                ok(list.copy(chats = personal, total = (list.total - list.chats.size + personal.size).coerceAtLeast(personal.size)))
            }
                ?: fail(ErrorCode.InvalidRequest, "Your computer sent unreadable chats.")
        }
    }

    private suspend fun dataLocked(query: DataQuery): Outcome<JsonElement> {
        val unsupported = "Sovra on your computer is too old to list its records. Update it."
        if (readsRecords == false) return fail(ErrorCode.InvalidRequest, unsupported)
        val result = sendLocked(true) { RemoteOperation.Data(it.generation, it.nonce, it.next, query.toJson()) }
        when (result) {
            is Outcome.Ok -> {
                recordsGeneration = session?.generation
                recordsKnown = true
            }
            is Outcome.Failed -> if (result.code == ErrorCode.InvalidRequest && query.isPlain && readsRecords != true) {
                recordsGeneration = session?.generation
                recordsKnown = false
                // Old servers cannot decode `data`, so they do not consume its sequence.
                // Renew before falling back to inspected controls; never replay input.
                disconnect()
                return fail(ErrorCode.InvalidRequest, unsupported)
            }
        }
        return result
    }

    suspend fun openWorkspace(plugin: String): Outcome<PluginWorkspace> = withClientLock(Priority.User) {
        if (!validWorkspacePlugin(plugin)) return@withClientLock fail(ErrorCode.InvalidRequest, "Choose an installed workspace from Skills.")
        when (val result = workspaceLocked(WorkspaceOperation.Open(plugin), true)) {
            is Outcome.Failed -> result
            is Outcome.Ok -> parseWorkspace(result.value)?.takeIf { it.plugin == plugin }?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "The workspace files could not be verified. Update the plugin on your computer and try again.")
        }
    }

    suspend fun workspaceMessage(workspace: PluginWorkspace, message: String): Outcome<JsonElement> = withClientLock(Priority.User) {
        if (utf8Length(message) > 66560) return@withClientLock fail(ErrorCode.InvalidRequest, "This workspace action contains too much data.")
        repeat(MAX_STALE_RETRIES) {
            val inspected = workspaceLocked(WorkspaceOperation.Inspect(workspace.id), false)
            if (inspected is Outcome.Failed) return@withClientLock inspected
            val value = (inspected as Outcome.Ok).value as? JsonObject
            val revision = (value?.get("revision") as? JsonPrimitive)?.content
            if (revision == null || (value?.get("package_sha256") as? JsonPrimitive)?.content != workspace.packageHash) {
                return@withClientLock fail(ErrorCode.InvalidRequest, "This plugin changed. Your draft is kept; reopen after reviewing its update.")
            }
            val result = workspaceLocked(WorkspaceOperation.Message(workspace.id, revision, message), false)
            if (result !is Outcome.Failed || result.code != ErrorCode.StaleObservation) return@withClientLock result
        }
        fail(ErrorCode.StaleObservation, "The workspace kept changing. Try again shortly.")
    }

    suspend fun closeWorkspace(id: Long) { withClientLock(Priority.User) { workspaceLocked(WorkspaceOperation.Close(id), false) } }

    private suspend fun workspaceLocked(request: WorkspaceOperation, read: Boolean): Outcome<JsonElement> =
        sendLocked(read) { RemoteOperation.Workspace(it.generation, it.nonce, it.next, request) }

    suspend fun screenshot(): Outcome<String> = withClientLock(Priority.User) {
        when (val response = controlLocked(UiRequest.Screenshot, null)) {
            is Outcome.Failed -> response
            is Outcome.Ok -> parseScreenshot(response.value)?.let(::ok)
                ?: fail(ErrorCode.InvalidRequest, "Your computer sent an unreadable screenshot.")
        }
    }

    /**
     * Send a chat message in one round-trip using the desktop's atomic `send_chat` action.
     * Reuses the held snapshot when already connected; refreshes once on `stale_observation`.
     * If an older desktop cannot decode `send_chat` before atomic send is
     * confirmed for this generation, caches `false` and disconnects so the caller can fall
     * back cleanly to the legacy multi-step typing flow.
     */
    suspend fun sendChat(
        text: String,
        chat: String? = null,
        expectAttachments: Boolean = false,
    ): Outcome<SendResult> = withClientLock(Priority.User) {
        val request = UiRequest.SendChat(chat, text, expectAttachments)
        validateUiRequest(request)?.let { return@withClientLock fail(ErrorCode.InvalidRequest, it) }
        if (supportsAtomicSend == false) {
            return@withClientLock fail(ErrorCode.InvalidRequest, ATOMIC_SEND_UNSUPPORTED)
        }
        sendAtomicLocked(request, "chat_session")
    }

    /** Send a Code request in one round-trip using the desktop's atomic `send_code` action. */
    suspend fun sendCode(
        text: String,
        session: String? = null,
    ): Outcome<SendResult> = withClientLock(Priority.User) {
        val request = UiRequest.SendCode(session, text)
        validateUiRequest(request)?.let { return@withClientLock fail(ErrorCode.InvalidRequest, it) }
        if (supportsAtomicSend == false) {
            return@withClientLock fail(ErrorCode.InvalidRequest, ATOMIC_SEND_UNSUPPORTED)
        }
        sendAtomicLocked(request, "code_session")
    }

    private suspend fun sendAtomicLocked(request: UiRequest, sessionKey: String): Outcome<SendResult> {
        repeat(MAX_STALE_RETRIES) {
            val snapshot = if (connected && held != null && heldInSession) {
                held!!
            } else {
                when (val inspected = inspectLocked()) {
                    is Outcome.Failed -> return inspected
                    is Outcome.Ok -> inspected.value
                }
            }
            if (request is UiRequest.SendChat && request.chat != null && snapshot.chatSession != request.chat) {
                return fail(ErrorCode.StaleObservation, "The chat changed. Reopen the conversation before sending.")
            }
            if (request is UiRequest.SendChat &&
                !snapshot.matchesAttachments(request.chat.takeIf { request.expectAttachments })
            ) {
                return fail(ErrorCode.InvalidRequest, "The attachments changed. Check the draft before sending.")
            }
            when (val response = controlLocked(request, snapshot.revision)) {
                is Outcome.Failed -> {
                    if (response.code == ErrorCode.StaleObservation) {
                        heldInSession = false
                        return@repeat
                    }
                    if (response.code == ErrorCode.InvalidRequest && response.message == LEGACY_DECODE_ERROR &&
                        supportsAtomicSend != true
                    ) {
                        atomicSendGeneration = session?.generation
                        atomicSendKnown = false
                        // Older servers could not decode `send_chat` / `send_code`, so the
                        // sequence is out of step. Reconnect before falling back.
                        disconnect()
                    }
                    return response
                }
                is Outcome.Ok -> {
                    atomicSendGeneration = session?.generation
                    atomicSendKnown = true
                    heldInSession = false
                    val obj = response.value as? JsonObject
                    if (obj == null || obj["delivered"] != JsonPrimitive(true)) {
                        return fail(ErrorCode.OutcomeUnknown, "Check the conversation before sending again. Your computer did not confirm delivery.")
                    }
                    val returnedSession = obj.textField(sessionKey)
                    val notice = obj.textField("notice")?.takeIf(String::isNotBlank)
                    return ok(SendResult(returnedSession, notice, obj.textField("told")?.takeIf(String::isNotBlank)))
                }
            }
        }
        return fail(ErrorCode.StaleObservation, "Sovra kept changing on your computer. Wait a moment and try again.")
    }

    /**
     * Inspect, re-find the control, then send the input against that fresh revision.
     * Never replays input whose outcome is unknown.
     */
    suspend fun act(intent: Intent, modelSearch: ElementRef? = null): Outcome<Delivered> =
        actChecked(intent, modelSearch) { true }

    /** A page shortcut must never submit files that appeared since the phone last looked. */
    internal suspend fun actInChat(intent: Intent, attachmentChat: String?): Outcome<Delivered> =
        actChecked(intent) { it.matchesAttachments(attachmentChat) }

    private fun InspectResult.matchesAttachments(attachmentChat: String?): Boolean {
        val hasFiles = elements.any { it.composerAction == "remove" }
        return attachmentNotice == null && when (attachmentChat) {
            null -> !hasFiles
            else -> hasFiles && chatSession == attachmentChat
        }
    }

    private suspend fun actChecked(
        intent: Intent,
        modelSearch: ElementRef? = null,
        attachmentsMatch: (InspectResult) -> Boolean,
    ): Outcome<Delivered> = withClientLock(Priority.User) {
        repeat(MAX_STALE_RETRIES) {
            val snapshot = when (val inspected = inspectLocked()) {
                is Outcome.Failed -> return@withClientLock inspected
                is Outcome.Ok -> inspected.value
            }
            // A computer user may have closed the picker between focusing search and editing it.
            if (modelSearch != null && chatModelChoices(snapshot.elements)?.search?.ref() != modelSearch) {
                return@withClientLock fail(ErrorCode.StaleObservation, "Reopen the chat model list to search again.")
            }
            if (!attachmentsMatch(snapshot)) {
                return@withClientLock fail(ErrorCode.InvalidRequest, "The attachments changed. Check the draft before sending.")
            }
            val request = when (val built = requestFor(intent, snapshot)) {
                is Outcome.Failed -> return@withClientLock built
                is Outcome.Ok -> built.value
            }
            when (val response = controlLocked(request, snapshot.revision)) {
                is Outcome.Failed -> if (response.code != ErrorCode.StaleObservation) return@withClientLock response
                is Outcome.Ok -> {
                    heldInSession = false
                    val next = ((response.value as? JsonObject)?.get("next") as? JsonPrimitive)?.takeIf { it.isString }?.content
                    return@withClientLock ok(Delivered(snapshot, next))
                }
            }
        }
        fail(ErrorCode.StaleObservation, "Sovra kept changing on your computer. Wait a moment and try again.")
    }

    private fun requestFor(intent: Intent, snapshot: InspectResult): Outcome<UiRequest> = when (intent) {
        is Intent.ChoosePictureModel -> {
            val button = snapshot.elements.firstOrNull { it.visible && it.disabled != true && it.composerAction == "picture_model" }
            if (snapshot.chatSession == intent.chat && button != null) ok(UiRequest.Click(button.target))
            else fail(ErrorCode.InvalidRequest, "Reopen the photo draft to choose its model.")
        }
        is Intent.AttachPhoto -> if (snapshot.chatSession == intent.chat && findComposer(snapshot) != null) {
            ok(UiRequest.AttachPhoto(intent.chat, intent.jpeg))
        } else fail(ErrorCode.InvalidRequest, "Reopen the chat where you chose the photo.")
        is Intent.Type -> ok(UiRequest.Type(intent.text))
        is Intent.Key -> ok(UiRequest.Key(intent.key))
        is Intent.Click, is Intent.Scroll -> {
            val ref = if (intent is Intent.Click) intent.element else (intent as Intent.Scroll).element
            val element = resolveElement(ref, snapshot)
            when {
                element == null -> fail(ErrorCode.StaleObservation, "That control is no longer on screen. Pick it again.")
                !element.visible || element.disabled == true -> fail(ErrorCode.InvalidRequest, "That control is hidden or unavailable right now.")
                intent is Intent.Click && intent.review?.matches(snapshot, element, ref.label) == false ->
                    fail(ErrorCode.StaleObservation, "The folder or request changed. Check it again before continuing.")
                intent is Intent.Click -> ok(UiRequest.Click(element.target))
                else -> ok(UiRequest.Scroll(element.target, (intent as Intent.Scroll).lines))
            }
        }
    }

    /**
     * Away from home every byte crosses a shared relay that slows a busy connection down,
     * and this is asked every couple of seconds. So the computer is told which view the
     * phone already holds and answers "unchanged" in a few bytes when nothing moved. A
     * computer that predates this ignores the value and sends the whole view, as before.
     */
    private suspend fun inspectLocked(): Outcome<InspectResult> = when (val response = controlLocked(UiRequest.Inspect, held?.view)) {
        is Outcome.Failed -> {
            lastInspectUnchanged = false
            response
        }
        is Outcome.Ok -> {
            lastLook = Any()
            val kept = held?.takeIf { isUnchanged(response.value, it) }
            if (kept != null) {
                lastInspectUnchanged = true
                heldInSession = true
                ok(kept)
            } else {
                lastInspectUnchanged = false
                held = parseInspect(response.value)
                heldInSession = held != null
                held?.let(::ok) ?: fail(ErrorCode.InvalidRequest, "Your computer sent an unreadable view.")
            }
        }
    }

    private suspend fun controlLocked(request: UiRequest, revision: String?): Outcome<JsonElement> {
        validateUiRequest(request)?.let { return fail(ErrorCode.InvalidRequest, it) }
        return sendLocked(!request.isMutation) { current ->
            RemoteOperation.Control(current.generation, current.nonce, current.next, revision, request)
        }
    }

    /**
     * @param needs a feature the computer must have listed at Hello. Without it nothing is sent:
     * an older computer cannot read the request and would end the connection.
     */
    private suspend fun sendLocked(read: Boolean, needs: String? = null, operation: (Session) -> RemoteOperation): Outcome<JsonElement> {
        for (attempt in 0 until 2) {
            if (session?.connection?.wasRevoked() == true) {
                return fail(ErrorCode.NotPaired, "Your computer disconnected this phone.")
            }
            session?.let { if (it.next > MAX_SESSION_REQUESTS || it.connection.isClosed()) disconnect() }
            if (session == null) {
                if (!read) return fail(ErrorCode.StaleSession, "Reconnected. Look at the screen again before sending input.")
                val hello = hello()
                if (hello is Outcome.Failed) return hello
            }
            val current = session!!
            if (needs != null && needs !in current.features) return fail(ErrorCode.InvalidRequest, UPDATE_FOR_WORKFLOWS)
            val request = operation(current)
            // Counted when it is handed over, as the desktop's SessionGuard counts what reaches it. A look
            // that gives way to the person's press before that must not leave the press a number too high.
            val response = exchange(current.connection, request) { current.next += 1 }
            if (response == null) {
                if (current.connection.wasRevoked()) {
                    return fail(ErrorCode.NotPaired, "Your computer disconnected this phone.")
                }
                disconnect()
                if (read && attempt == 0) continue
                return if (read) {
                    fail(ErrorCode.Unreachable, "Lost the connection to your computer.")
                } else {
                    fail(ErrorCode.OutcomeUnknown, "The connection dropped before your computer replied. Check the screen before trying again.")
                }
            }
            when (response) {
                is RemoteResponse.Result -> {
                    if (request is RemoteOperation.Control) windowShut = false
                    return ok(response.value)
                }
                is RemoteResponse.Error -> {
                    // A closed window is not access switched off: the session stays, so the
                    // agents and the bell go on being read and answered over it.
                    val window = response.code == ErrorCode.Disabled && (response.windowClosed || windowShut && request is RemoteOperation.Control)
                    if (response.code == ErrorCode.Disabled && !window) windowShut = false
                    if (!window && response.code in setOf(ErrorCode.StaleSession, ErrorCode.Disabled, ErrorCode.NotPaired)) {
                        disconnect()
                        if (read && attempt == 0 && response.code == ErrorCode.StaleSession) continue
                    }
                    return Outcome.Failed(response.code, response.message, response.windowClosed)
                }
                else -> return fail(ErrorCode.UnsupportedVersion, "Your computer answered unexpectedly. Update both apps.")
            }
        }
        return fail(ErrorCode.Unreachable, "Your computer is not reachable right now.")
    }

    private suspend fun hello(): Outcome<Unit> {
        val address = desktop ?: return fail(ErrorCode.NotPaired, "Pair this phone with your computer first.")
        val connection = when (val connected = connect(address)) {
            is Outcome.Failed -> return connected
            is Outcome.Ok -> connected.value
        }
        val response = exchange(connection, RemoteOperation.Hello)
        // Leaving a computer can close its endpoint while Hello is in flight.
        if (closed) {
            connection.close()
            return fail(ErrorCode.Unreachable, "Remote control is paused.")
        }
        if (response is RemoteResponse.Ready && response.version == PROTOCOL_VERSION) {
            session = Session(connection, response.generation, response.session, 1, response.features)
            features = response.features
            desktop = followed(address, response.address)
            val reported = response.address
            val name = response.computerName.takeIf { reported == null || reported.device == address.device }
            onReady?.invoke(this, name)
            return ok(Unit)
        }
        connection.close()
        return when (response) {
            null -> fail(ErrorCode.Unreachable, "Your computer did not answer.")
            is RemoteResponse.Error -> fail(response.code, response.message)
            else -> fail(ErrorCode.UnsupportedVersion, "Your computer runs a different Sovra version. Update both apps.")
        }
    }

    private suspend fun connect(address: PeerAddress): Outcome<DesktopConnection> {
        if (closed) return fail(ErrorCode.Unreachable, "Remote control is paused.")
        return try {
            val connection = transport.connect(address)
            if (connection.peer() != address.device) {
                connection.close()
                fail(ErrorCode.InvalidRequest, "That computer's identity does not match the one you paired with.")
            } else ok(connection)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            fail(ErrorCode.Unreachable, error.message?.takeIf { it.isNotBlank() } ?: "Your computer is not reachable right now.")
        }
    }

    /** null means "no usable reply": transport failure, timeout or malformed message. */
    private suspend fun exchange(connection: DesktopConnection, operation: RemoteOperation, onSend: () -> Unit = {}): RemoteResponse? {
        // Building and reading the messages happens off the screen's thread: a whole
        // screen or a 20 MB attachment would otherwise freeze typing and scrolling.
        val request = withContext(Dispatchers.Default) { encodeRequest(operation) }
        if (utf8Length(request) > MAX_REQUEST_BYTES) return null
        return try {
            // Allow the desktop to finish, plus time for a slow relay. Rust resets
            // the wait on each reply chunk and still caps the whole exchange at 180 s.
            val waitSeconds = when (operation) {
                is RemoteOperation.Workspace -> 70u
                is RemoteOperation.Agent, is RemoteOperation.Workflow, is RemoteOperation.Data -> 30u
                is RemoteOperation.Control -> 20u
                RemoteOperation.Hello, RemoteOperation.Disconnect, is RemoteOperation.Pair -> 8u
            }
            onSend()
            val reply = connection.request(request, waitSeconds)
            withContext(Dispatchers.Default) { decodeResponse(reply) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    private fun disconnect() {
        session?.connection?.close()
        session = null
        heldInSession = false
    }

    /** Stop all traffic (app suspended or leaving). A new client is needed afterwards. */
    suspend fun close() {
        closed = true
        disconnect()
        if (ownsTransport) transport.close()
    }
}
