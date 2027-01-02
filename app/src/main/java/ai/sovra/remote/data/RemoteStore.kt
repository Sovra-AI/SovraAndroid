/*
 * App-wide remote-control state. Owns one RemoteClient for the paired computer,
 * refreshes the view only while the remote screen is in the foreground (the desktop keeps an
 * idle connection for 90 s, and the contract forbids polling while suspended), reads only
 * the notifications while the person asked to stay connected in the background, remembers where
 * the computer says it is after every Hello, and maps each desktop error to its own
 * recovery path.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.AgentReply
import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.ChatUpdate
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.ChatList
import ai.sovra.remote.protocol.ChatMediaSource
import ai.sovra.remote.protocol.DetailChat
import ai.sovra.remote.protocol.MediaLibraryRow
import ai.sovra.remote.protocol.MAX_DATA_PAGE
import ai.sovra.remote.protocol.MediaMeta
import ai.sovra.remote.protocol.FolderListing
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.Intent
import ai.sovra.remote.protocol.LibraryQuery
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.PhoneTransport
import ai.sovra.remote.protocol.SavedOutput
import ai.sovra.remote.protocol.startConnectorSetup
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.Route
import ai.sovra.remote.protocol.Skill
import ai.sovra.remote.protocol.WORKFLOWS_FEATURE
import ai.sovra.remote.protocol.WorkflowRequest
import ai.sovra.remote.protocol.decodeTicket
import ai.sovra.remote.protocol.fail
import ai.sovra.remote.protocol.findStop
import ai.sovra.remote.protocol.QuietLooks
import ai.sovra.remote.protocol.isSaidInTheChat
import ai.sovra.remote.protocol.loadSkills
import ai.sovra.remote.protocol.openConversation
import ai.sovra.remote.protocol.Priority
import ai.sovra.remote.protocol.sendChatMessage
import ai.sovra.remote.protocol.NO_SUCH_CHOICE
import ai.sovra.remote.protocol.bringBackWords
import ai.sovra.remote.protocol.savedWords
import ai.sovra.remote.protocol.sendCodeRequest
import ai.sovra.remote.protocol.stopWork
import ai.sovra.remote.protocol.WaitingMessage
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [WindowClosed]: connected, and Sovra runs on the computer, but its window is closed. The
 * agents and the bell work as when [Connected]; only what shows the computer's screen waits.
 */
enum class Phase { Loading, Unpaired, Connecting, Connected, WindowClosed, Unreachable, Disabled, Busy, Revoked, Incompatible }

enum class Tone { Info, Success, Warning, Danger }

/** @property stays until the person hides it, also when it is no problem: nothing else on screen says it. */
data class Notice(val tone: Tone, val text: String, val stays: Boolean = tone == Tone.Warning || tone == Tone.Danger)

data class RemoteState(
    val phase: Phase = Phase.Loading,
    val desktop: SavedDesktop? = null,
    val snapshot: InspectResult? = null,
    val updatedAt: Long = 0,
    /** Last desktop message for the current phase, shown verbatim (never parsed). */
    val detail: String? = null,
    val notice: Notice? = null,
    val working: Boolean = false,
    val disconnecting: Boolean = false,
    /** Sovra's `/` skills, refreshed from the paired computer (null until loaded). */
    val skills: List<Skill>? = null,
    /** [skills] is everything that is switched on there, not only what a menu showed. */
    val skillsComplete: Boolean = false,
    /** Retained across transient failures; null for computers without records support. */
    val chats: ChatList? = null,
    val hasReadChats: Boolean = false,
    val chatsError: String? = null,
    val preferences: Preferences = Preferences(),
    /** Live progress while connecting or retrying; null once connected. */
    val progress: ConnectionProgress? = null,
    /** How the connection reaches the computer, while connected. */
    val route: Route? = null,
    /** Commands the open chat is waiting for the person to allow. */
    val chatUpdate: ChatUpdate = ChatUpdate(),
    /** The chat [chatUpdate] was read from. Kept while Sovra's window is closed, when no chat is shown. */
    val chatUpdateOf: String? = null,
    /** Words of the person that the computer took and will not send any more. */
    val wordsLeft: WordsLeft? = null,
    /** The open chat while it is certain that nothing is being answered there, by [QuietLooks]. */
    val quiet: String? = null,
    /** What the computer said it answers; null until it has said Hello. */
    val features: Set<String>? = null,
) {
    /** The computer answers about its workflows. Null while that is not known yet. */
    val offersWorkflows: Boolean? get() = features?.contains(WORKFLOWS_FEATURE)
}

/** @property text what the person wrote, more than one message with an empty line between them. */
data class WordsLeft(val chat: String, val text: String)

/** Bounded exponential backoff with full jitter, 1 s to 30 s, as the desktop contract asks. */
class Backoff(private val minMs: Long = 1000, private val maxMs: Long = 30_000) {
    private var attempt = 0
    fun next(): Long {
        val ceiling = minOf(maxMs, minMs shl attempt)
        attempt = minOf(attempt + 1, 16)
        return maxOf(minMs, (ceiling * Random.nextDouble()).toLong())
    }
    fun reset() {
        attempt = 0
    }
}

typealias TransportFactory = suspend (reach: Reach) -> PhoneTransport

class RemoteStore internal constructor(
    private val storage: Storage,
    private val factory: TransportFactory,
    private val scope: CoroutineScope,
    private val transportHost: TransportHost? = null,
) {
    constructor(storage: Storage, factory: TransportFactory) :
        this(storage, factory, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), null)

    constructor(storage: Storage, transportHost: TransportHost) :
        this(storage, transportHost::acquire, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), transportHost)

    private val _state = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = _state

    private val connection: OnlyOne<RemoteClient> = OnlyOne {
        val reach = _state.value.preferences.reach
        val transport = transportHost?.acquire(reach) ?: factory(reach)
        RemoteClient(transport, _state.value.desktop?.address, ::follow, ownsTransport = transportHost == null)
    }
    private val client get() = connection.current
    private var timer: Job? = null

    /** The remote screen is showing. */
    private var foreground = false

    /** The person asked to stay connected, and the service that does it is running. */
    private var kept = false
    private val live get() = foreground || kept

    /**
     * The last look at the computer's screen that was answered found its window closed. A
     * read of the notifications says nothing about the window, and neither does a moment
     * without the computer: only a look that works, or access switched off, ends this.
     */
    private var windowWasClosed = false

    /** The computer's coding agents and its notifications. */
    val agents = AgentCenter()

    /** The computer's workflows, and the presses about them. */
    val workflows = WorkflowCenter()
    internal val meetings = MeetingNotebook(scope, object : MeetingShelf {
        override fun read() = storage.loadDesktop()?.let { storage.loadMeeting(it.address.device) }
        override fun write(kept: KeptMeeting?) {
            _state.value.desktop?.let { storage.saveMeeting(it.address.device, kept) }
        }
    }, tasksAdded = { project -> taskBooks[project]?.refresh() }) { if (retired) null else client }
    internal val groups = GroupBook(scope) { if (retired) null else client }

    /** What Sovra knows. It is read and changed without Sovra's window, so it finds its own way to the computer. */
    internal val knowledge = KnowledgeBook(scope, object : KnowledgeShelf {
        override fun read() = storage.loadDesktop()?.let { storage.loadKnowledge(it.address.device) }.orEmpty()
        override fun write(unsaved: Writing) {
            _state.value.desktop?.let { storage.saveKnowledge(it.address.device, unsaved) }
        }
    }) { runCatching { ensureClient() }.getOrNull() }

    /** The paired computer was forgotten or replaced: drop what was shown of it. */
    var onComputerGone: (() -> Unit)? = null
    private var retired = false
    private var pairing = false
    internal var replaceSession: ((RemoteStore) -> Unit)? = null
    internal val drafts = storage.loadDesktop()?.let {
        storage.drafts.getOrPut(it.address.device) { mutableMapOf() }
    } ?: mutableMapOf<String, String>()

    /** What was typed in Chat and Code and not sent, for Android to save: the computer it is for, then the words. */
    internal fun wordsToSave() = listOf(_state.value.desktop?.address?.device.orEmpty()) + savedWords(drafts)

    /**
     * The screens show, with what Android [saved] of these words before. It comes back only into an app that has
     * just started. One that still ran meanwhile knows what was sent or taken out since.
     */
    internal fun shows(saved: List<String>? = null) {
        if (!storage.hasShown && saved?.first() == _state.value.desktop?.address?.device) bringBackWords(drafts, saved.orEmpty().drop(1))
        storage.hasShown = true
    }

    internal val moreFields = storage.loadDesktop()?.let {
        storage.moreFields.getOrPut(it.address.device) { mutableMapOf() }
    } ?: mutableMapOf<String, String>()
    internal val hints get() = storage.hints

    /** What **Later** put off. Kept here, so it is still put off on the way back from Settings. It does not outlive the app. */
    internal val putOff = MutableStateFlow(PutOff())

    /** What the person asked of Code, and how far the way there is. A visit to Settings does not end that. */
    internal val codeVisits = CodeVisits()

    /**
     * What an empty chat is called while the computer does not say which chat is open, as older
     * ones do not. **New chat** gives it another name: there is nothing else to tell two apart by.
     */
    internal val unnamedChat = MutableStateFlow("chat")

    internal fun anotherUnnamedChat() {
        unnamedChat.value = "chat ${System.currentTimeMillis()}"
    }
    val computers get() = storage.savedComputers()

    // A new store owns every callback and client for the next computer. Old work
    // cannot obtain its client, even if an earlier connection finishes binding late.
    private fun retire() {
        retired = true
        foreground = false
        kept = false
        burstUntilMs = 0L
        consecutiveUnreachable = 0
        lastChatSessionForUpdate = null
        forceNextMessagesPoll = false
        shut(releaseHost = false)
        agents.onInbox = null
        _state.value.desktop?.let { storage.agentWriting[it.address.device] = agents.unsent() }
        agents.reset()
        workflows.reset()
        meetings.leave()
        knowledge.leave()
        closeTasks()
        groups.reset()
        onComputerGone?.invoke()
        onComputerGone = null
        val replace = replaceSession ?: return
        replaceSession = null
        // In the scope of this one: whoever ends that ends every store that came after the first.
        val next = RemoteStore(storage, factory, scope, transportHost)
        if (transportHost == null) next.closing = closing
        next.replaceSession = replace
        replace(next)
    }

    fun selectComputer(device: String): Boolean {
        if (replaceSession == null || retired || pairing || _state.value.disconnecting) return false
        if (device == _state.value.desktop?.address?.device) return true
        val next = computers.singleOrNull { it.address.device == device } ?: return false
        if (!storage.saveDesktop(next)) {
            setNotice(Notice(Tone.Danger, "Couldn’t switch computers. Check your phone’s storage and try again."))
            return false
        }
        retire()
        return true
    }

    /** The endpoint being closed after the screen was left; a new try waits for it, so the close can never land on the connection that replaces it. */
    private var closing: Job? = null
    private var fetchingSkills: Deferred<Boolean>? = null
    private val backoff = Backoff()
    private var consecutiveUnreachable = 0
    private var burstUntilMs = 0L
    private var lastChatSessionForUpdate: String? = null
    private var forceNextMessagesPoll = false

    /** Nobody is looking: give an unreachable computer much longer between tries. */
    private val keptBackoff = Backoff(KEPT_MS, KEPT_MAX_MS)

    init {
        val desktop = storage.loadDesktop()
        desktop?.let { storage.agentWriting.remove(it.address.device) }?.let(agents::restoreWriting)
        _state.value = RemoteState(
            phase = if (desktop != null) Phase.Connecting else Phase.Unpaired,
            desktop = desktop,
            preferences = storage.loadPreferences(),
        )
    }

    private fun phaseFor(code: ErrorCode): Phase = when (code) {
        ErrorCode.Unreachable -> Phase.Unreachable
        ErrorCode.Disabled -> Phase.Disabled
        ErrorCode.Busy -> Phase.Busy
        ErrorCode.NotPaired -> Phase.Revoked
        ErrorCode.UnsupportedVersion -> Phase.Incompatible
        else -> Phase.Connected
    }

    /** Phone access switched off, a phone the computer forgot, or an update needed: no longer only a closed window. */
    private fun endsWindowClosed(phase: Phase) = phase == Phase.Disabled || phase == Phase.Revoked || phase == Phase.Incompatible

    private suspend fun ensureClient(): RemoteClient {
        if (transportHost == null) closing?.join()
        check(!retired)
        val remote = connection.get()
        if (retired) {
            connection.take()?.close()
            throw IllegalStateException("Store retired")
        }
        return remote
    }

    // Keep names and routing hints together. Storage disambiguates duplicate names,
    // so use its final label in the UI too, including when the address did not move.
    private fun follow(remote: RemoteClient, computerName: String?) {
        if (!retired && client === remote) _state.update { it.copy(features = remote.features) }
        if (retired || pairing || !live || _state.value.disconnecting || client !== remote) return
        val saved = _state.value.desktop ?: return
        val address = remote.address ?: return
        val name = computerName?.ifEmpty { "My computer" } ?: saved.name
        if (address == saved.address && name == saved.name) return
        val desktop = storage.refreshDesktop(saved, saved.copy(address = address, name = name)) ?: return
        if (desktop != saved) _state.update { if (it.desktop == saved) it.copy(desktop = desktop) else it }
    }

    private suspend fun resetClient() {
        val old = connection.take()
        fetchingSkills = null
        _state.update { it.copy(skills = null) }
        runCatching { old?.close() }
    }

    private fun schedule(delayMs: Long) {
        timer?.cancel()
        timer = if (live && !retired && !_state.value.working) {
            scope.launch { delay(delayMs); refresh() }
        } else null
    }

    private fun cancelTimer() {
        timer?.cancel()
        timer = null
    }

    private fun refreshAfterAction() {
        cancelTimer()
        scope.launch { refresh() }
    }

    /** Record a step of the current connection attempt. */
    private fun reaching(step: ConnectionProgress.Step) {
        _state.update {
            val progress = it.progress
            if (progress == null) {
                it.copy(progress = ConnectionProgress(step, 1, System.currentTimeMillis(), null))
            } else {
                // A new try after a wait counts as the next attempt.
                val next = progress.step == ConnectionProgress.Step.Waiting && step != ConnectionProgress.Step.Waiting
                it.copy(progress = progress.copy(step = step, attempt = if (next) progress.attempt + 1 else progress.attempt, retryAt = null))
            }
        }
    }

    /** The try failed: wait, then try again. */
    private fun retryLater() {
        val delayMs = backoff.next()
        reaching(ConnectionProgress.Step.Waiting)
        _state.update { it.copy(progress = it.progress?.copy(retryAt = System.currentTimeMillis() + delayMs)) }
        schedule(delayMs)
    }

    suspend fun pair(link: String, phoneName: String): Outcome<Unit> {
        if (retired || pairing || _state.value.disconnecting) return fail(ErrorCode.Busy, "Please wait and try again.")
        pairing = true
        return try {
            pairOnce(link, phoneName)
        } finally {
            pairing = false
            if (!retired && live) schedule(0)
        }
    }

    private suspend fun pairOnce(link: String, phoneName: String): Outcome<Unit> {
        // The link is a bearer credential: it is decoded here and never stored or logged.
        val ticket = decodeTicket(link)
            ?: return fail(ErrorCode.InvalidInvitation, "That is not a Sovra pairing code. Scan the code shown on your computer.")
        if (transportHost == null) closing?.join()
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { resetClient() }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        // A dedicated client: the shared one may be mid-refresh for another computer.
        val remote = try {
            val reach = _state.value.preferences.reach
            val transport = transportHost?.acquire(reach) ?: factory(reach)
            RemoteClient(transport, null, ownsTransport = transportHost == null)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return fail(ErrorCode.Unreachable, "Could not start a secure connection: ${error.message}")
        }
        val result = try {
            remote.pair(ticket, phoneName)
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { remote.close() } }
        }
        if (result is Outcome.Failed) return result
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        resetClient()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val address = (result as Outcome.Ok).value
        val name = ticket.computerName?.trim() ?: computers.firstOrNull { it.address.device == address.device }?.name ?: "My computer"
        val desktop = SavedDesktop(address, name, System.currentTimeMillis())
        if (!storage.saveDesktop(desktop)) {
            return fail(ErrorCode.StorageUnavailable, "Your computer paired this phone, but it could not be remembered. Pair again before closing the app.")
        }
        if (replaceSession != null) {
            retire()
        } else {
            _state.value = RemoteState(phase = Phase.Connecting, desktop = storage.loadDesktop(), preferences = _state.value.preferences)
        }
        // A background refresh that ran while the old connection closed may have opened
        // one to the computer just replaced. Drop it; the next refresh dials the new one.
        resetClient()
        return Outcome.Ok(Unit)
    }

    /** The person pulled down on the open screen. Read it again now, ahead of the usual wait. */
    suspend fun pullScreen() {
        if (_state.value.desktop == null) return
        forceNextMessagesPoll = true
        pullNow()
    }

    /** Chat and Chats both come from the latest look at the computer. */
    suspend fun pullConversation() = pullScreen()

    suspend fun pullChats() { pullScreen(); fetchChats() }

    /** Skills: read the catalogue again, including workspaces installed since the last look. */
    suspend fun pullSkills() {
        fetchSkills(force = true)
    }

    /** Connection: skip the wait and try again, including after the computer forgot this phone. */
    suspend fun pullConnection() {
        if (_state.value.desktop == null) return
        foreground = true // pulling on the screen means it is showing
        if (_state.value.phase == Phase.Revoked || _state.value.phase == Phase.Incompatible) {
            _state.update { it.copy(phase = Phase.Connecting) }
        }
        backoff.reset()
        pullNow()
    }

    // Switching tabs cancels the page's pull gesture. Once the old timer has been
    // cancelled the store must finish the read and schedule the next one itself.
    private suspend fun pullNow() {
        timer?.cancel()
        timer = null
        scope.async { refresh() }.await()
    }

    /** How many looks at the computer are running. */
    private val looks = MutableStateFlow(0)

    suspend fun refresh() {
        looks.update { it + 1 }
        try {
            look()
        } finally {
            looks.update { it - 1 }
        }
    }

    /** A look after a request. One that is already running will do: no second one beside it. */
    private fun lookOnce(): Job = scope.launch {
        if (looks.value == 0) refresh() else looks.first { it == 0 }
    }

    private suspend fun look() {
        if (_state.value.desktop == null) return
        // The app was left and was not asked to stay connected: an action that ends
        // now must not open the connection again, where nothing would close it.
        if (retired || pairing || !live) return
        if (transportHost == null) {
            closing?.join()
            closing = null
        }
        if (!foreground && kept) return refreshKept()
        val reconnecting = client?.connected != true
        if (reconnecting) reaching(if (client == null) ConnectionProgress.Step.Starting else ConnectionProgress.Step.Reaching)
        val remote = try {
            ensureClient()
        } catch (error: Exception) {
            _state.update { it.copy(phase = Phase.Unreachable, detail = error.message) }
            retryLater()
            return
        }
        if (reconnecting) reaching(ConnectionProgress.Step.Reaching)
        val begun = quietLooks.begin()
        val first = remote.inspect()
        if (retired || pairing || client !== remote || _state.value.desktop == null || _state.value.disconnecting) return
        // A refusal that does not say why may be about that one request only: it waited too
        // long on a busy computer, or phone control was switched off and on again. The session
        // went with it, so the screen is asked for once more on a new one before anything is
        // concluded. Not while the window is already known to be closed: an older computer
        // refuses every look then, and a window that is back answers the next one. That is
        // still known after a moment without the computer, when the phase says something else.
        val knownClosed = windowWasClosed || _state.value.phase == Phase.WindowClosed
        val view = if (first is Outcome.Failed && first.code == ErrorCode.Disabled && !first.windowClosed && !knownClosed) {
            val again = remote.inspect()
            if (retired || pairing || client !== remote || _state.value.desktop == null || _state.value.disconnecting) return
            again
        } else first
        when (view) {
            is Outcome.Ok -> {
                backoff.reset()
                consecutiveUnreachable = 0
                windowWasClosed = false
                closedPlansRead = false
                val session = view.value.chatSession
                val generating = findStop(view.value) != null
                val inBurst = System.currentTimeMillis() < burstUntilMs
                val unchanged = remote.lastInspectUnchanged
                val look = remote.lastLook
                val needMessages = session != null && (
                    !unchanged ||
                    session != lastChatSessionForUpdate ||
                    forceNextMessagesPoll ||
                    inBurst ||
                    generating ||
                    // An approved plan is made into a workflow in a while, or its reply ends first.
                    _state.value.chatUpdate.plans.values.any { message -> message.plans.items.any { it.approved } }
                )
                var unread = false
                val update = when {
                    session == null -> ChatUpdate()
                    needMessages -> {
                        forceNextMessagesPoll = false
                        val previous = _state.value
                        val held = if (session == previous.chatUpdateOf) previous.chatUpdate else ChatUpdate()
                        val includeResearch = previous.snapshot?.chatSession == session && previous.chatUpdate.report != null
                        when (val page = remote.messages(session, view.value, held, includeResearch)) {
                            is Outcome.Ok -> {
                                planSubjects(page.value)
                                page.value
                            }
                            is Outcome.Failed -> {
                                unread = true
                                if (session == lastChatSessionForUpdate) _state.value.chatUpdate else ChatUpdate()
                            }
                        }
                    }
                    else -> _state.value.chatUpdate
                }
                lastChatSessionForUpdate = session
                if (retired || pairing || client !== remote || _state.value.desktop == null || _state.value.disconnecting) return
                val route = remote.route
                val plans = update.plans.values.flatMap { it.plans.items }
                // The helper may only be starting on a plan that was approved a moment ago, here or at the computer.
                val approved = plans.filter { it.approved }.map { it.plan }.toSet()
                if (!approvedSeen.containsAll(approved)) quietLooks.anew()
                approvedSeen = approved
                // What is held of a chat that could not be read now may be older than this look.
                val quiet = quietLooks.after(view.value, begun, look).takeUnless { unread }
                _state.update {
                    it.copy(
                        phase = Phase.Connected, snapshot = view.value, updatedAt = System.currentTimeMillis(),
                        detail = null, progress = null, route = route, chatUpdate = update, chatUpdateOf = session,
                        quiet = quiet, wordsLeft = it.wordsLeft?.takeIf { left -> left.chat == quiet },
                    )
                }
                // Also where the screen is the same as before: it takes two such looks.
                if (session != null && (needMessages || _state.value.wordsLeft == null)) lookAfterWaiting(remote, session)
                scope.launch { agents.poll(remote) }
                // While the helper writes in the chat a workflow was made in, it can still change its steps.
                workflows.mayChange(if (generating) plans.mapNotNull { it.workflow }.toSet() else emptySet())
                schedule(nextRefreshDelayMs(_state.value.preferences.refreshMs, route, generating, inBurst))
            }
            is Outcome.Failed -> {
                if (view.code == ErrorCode.NotPaired) {
                    clearPairing(confirmed = true)
                    return
                }
                // Only the window is closed: stay connected for the agents and the bell, and
                // keep looking, so the pages come back by themselves when the window does.
                // The screen was asked for twice by now, so one refusal that was only about its
                // own request is never taken for a closed window.
                if (view.code == ErrorCode.Disabled) {
                    val closed = onlyWindowClosed(view, remote, agents)
                    if (retired || pairing || client !== remote || _state.value.desktop == null || _state.value.disconnecting) return
                    if (closed) {
                        backoff.reset()
                        consecutiveUnreachable = 0
                        windowWasClosed = true
                        _state.update { it.copy(phase = Phase.WindowClosed, updatedAt = System.currentTimeMillis(), detail = null, progress = null, route = remote.route) }
                        scope.launch { agents.poll(remote) }
                        if (foreground) scope.launch { readPlans(remote) }
                        // Nothing on screen waits for these looks: they only find out when the window opens.
                        schedule(closedLookMs(_state.value.preferences.refreshMs))
                        return
                    }
                }
                val phase = phaseFor(view.code)
                if (endsWindowClosed(phase)) windowWasClosed = false
                _state.update { it.copy(phase = if (phase == Phase.Connected) it.phase else phase, detail = view.message, route = remote.route) }
                if (phase == Phase.Revoked || phase == Phase.Incompatible) {
                    _state.update { it.copy(progress = null) }
                    return // needs the person, not a retry
                }
                if (view.code == ErrorCode.Unreachable) handleUnreachable()
                retryLater()
            }
        }
    }

    private suspend fun handleUnreachable() {
        consecutiveUnreachable += 1
        val host = transportHost
        if (host != null) {
            // Refresh routes on the warm endpoint first; only rebind after repeated failures
            // or when the home relay is still disconnected.
            host.networkChanged()
            if (consecutiveUnreachable >= 2 || !host.relayConnected()) {
                host.invalidateIfUnhealthy(force = consecutiveUnreachable >= 2)
                resetClient()
            }
        } else {
            resetClient()
        }
    }

    /** The app is closed and the person asked to stay connected: only the notifications are read. */
    private suspend fun refreshKept() {
        val remote = runCatching { ensureClient() }.getOrNull()
        val result = if (remote == null) fail(ErrorCode.Unreachable, "Could not start a secure connection.") else agents.pollInbox(remote)
        if (retired || pairing || foreground || client !== remote || _state.value.desktop == null || _state.value.disconnecting) return // the screen came back and has its own refresh, or the phone was disconnected
        when (result) {
            is Outcome.Ok -> {
                keptBackoff.reset()
                consecutiveUnreachable = 0
                // The notifications say nothing about the window: one known to be closed stays so
                // until the screen is back and looks, so the page left open is the page found.
                // Also after a read that failed in between: the computer answering again does
                // not mean its window opened.
                _state.update { it.copy(phase = if (windowWasClosed) Phase.WindowClosed else Phase.Connected, detail = null, progress = null, route = remote?.route) }
                schedule(if (agents.state.value.inboxTooOld) KEPT_MAX_MS else KEPT_MS)
            }
            is Outcome.Failed -> {
                if (result.code == ErrorCode.NotPaired) return clearPairing(confirmed = true)
                val phase = phaseFor(result.code)
                if (endsWindowClosed(phase)) windowWasClosed = false
                _state.update { it.copy(phase = if (phase == Phase.Connected) it.phase else phase, detail = result.message) }
                if (phase == Phase.Revoked || phase == Phase.Incompatible) return // needs the person
                if (result.code == ErrorCode.Unreachable) handleUnreachable()
                schedule(keptBackoff.next())
            }
        }
    }

    /** Hold the connection while the app is closed. Owned by `KeepConnectedService`. */
    fun keepLive(on: Boolean) {
        if (retired || kept == on) return
        kept = on
        if (foreground) return
        keptBackoff.reset()
        if (on) scope.launch { refresh() } else shut(releaseHost = true)
    }

    fun startLive() {
        if (retired || foreground) return
        foreground = true
        cancelTimer()
        backoff.reset()
        consecutiveUnreachable = 0
        // The old session ended when the screen was left: say so until a new one answers.
        // Not with the window closed: nothing of the computer's screen is shown then, and the
        // agents page the person was on must not be taken away and brought back for one look.
        // Not while the connection was kept open either: nothing is being reconnected, so
        // nothing says so and no button waits.
        val open = closing?.isActive != true && client?.connected == true
        _state.update { it.copy(progress = null, phase = if (it.phase == Phase.Connected && !open) Phase.Connecting else it.phase) }
        scope.launch { refresh() }
    }

    /**
     * Skip the wait and try to connect now. Also the way out of a state that does not retry by
     * itself (the computer said it does not know this phone, or needs an update).
     */
    fun retryNow() {
        if (!foreground) return startLive()
        val progress = _state.value.progress
        if (progress != null && progress.step != ConnectionProgress.Step.Waiting) return // a try is already running
        _state.update { if (it.phase == Phase.Revoked || it.phase == Phase.Incompatible) it.copy(phase = Phase.Connecting) else it }
        backoff.reset()
        cancelTimer()
        scope.launch { refresh() }
    }

    /**
     * Called when the OS reports a real network or link change. Refreshes the warm endpoint
     * immediately and skips backoff if currently unreachable or waiting to retry.
     */
    fun onNetworkChanged() {
        if (retired || !live || _state.value.desktop == null) return
        consecutiveUnreachable = 0
        backoff.reset()
        keptBackoff.reset()
        val waiting = _state.value.phase == Phase.Unreachable ||
            _state.value.progress?.step == ConnectionProgress.Step.Waiting
        scope.launch {
            transportHost?.networkChanged()
            if (!retired && live && waiting) {
                if (foreground) retryNow()
                else if (kept) {
                    cancelTimer()
                    refresh()
                }
            }
        }
    }

    fun stopLive() {
        meetings.keep()
        knowledge.keep()
        if (!foreground && kept) return
        foreground = false
        if (!kept) return shut(releaseHost = true)
        _state.update { it.copy(progress = null) }
        schedule(KEPT_MS)
    }

    /** Connection options changed: the next connection uses them. */
    fun reconnect() {
        stopLive()
        if (kept) scope.launch {
            transportHost?.invalidateIfUnhealthy(force = true)
            resetClient()
            refresh()
        }
    }

    private fun shut(releaseHost: Boolean = true) {
        cancelTimer()
        // Leaving closes the endpoint: no background traffic unless it was asked for.
        val earlier = closing
        closing = scope.launch {
            earlier?.join()
            resetClient()
            if (releaseHost && !live && !retired) transportHost?.shutdown()
        }
        _state.update { it.copy(progress = null, route = null) }
    }

    /**
     * Runs in the store's own scope, so leaving a screen never cuts a flow off between
     * an inspection and its input; "working" always clears.
     */
    private suspend fun <T> run(task: suspend (RemoteClient) -> Outcome<T>): Outcome<T>? = scope.async { runHere(task) }.await()

    private suspend fun <T> runHere(task: suspend (RemoteClient) -> Outcome<T>): Outcome<T>? {
        val remote = runCatching { ensureClient() }.getOrNull() ?: return null
        cancelTimer()
        _state.update { it.copy(working = true) }
        val result = try {
            task(remote)
        } finally {
            _state.update { it.copy(working = false) }
        }
        // Connection-level failures (phone control off, unreachable…) get their own card after the refresh.
        if (result is Outcome.Failed && phaseFor(result.code) == Phase.Connected) {
            _state.update { it.copy(notice = Notice(if (result.code == ErrorCode.OutcomeUnknown) Tone.Warning else Tone.Danger, result.message)) }
        }
        refreshAfterAction()
        return result
    }

    suspend fun act(intent: Intent): Boolean = run { it.act(intent) } is Outcome.Ok

    /** Run a navigation flow (open a chat, search, new chat…) and refresh afterwards. */
    suspend fun outputs(chat: String): Outcome<List<SavedOutput>> =
        client?.outputs(chat) ?: fail(ErrorCode.Unreachable, "Reconnect to open your results.")

    suspend fun fetchAttachment(chat: String, file: ai.sovra.remote.protocol.ChatAttachment, thumbnail: Boolean = false): Outcome<Pair<String, ByteArray>> =
        client?.fetchAttachment(chat, file, thumbnail) ?: fail(ErrorCode.Unreachable, "Reconnect to open your attachment.")

    suspend fun fetchOutput(chat: String, item: SavedOutput): Outcome<ByteArray> =
        client?.fetchOutput(chat, item) ?: fail(ErrorCode.Unreachable, "Reconnect to open your result.")

    suspend fun fetchMedia(
        source: ChatMediaSource,
        thumbnail: Boolean = false,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
        writeChunk: (ByteArray) -> Unit,
    ): Outcome<MediaMeta> {
        val remote = try {
            ensureClient()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return fail(ErrorCode.Unreachable, "Reconnect to open this media.")
        }
        return remote.fetchMedia(source, thumbnail = thumbnail, onProgress = onProgress, writeChunk = writeChunk)
    }

    suspend fun library(project: String? = null, query: String? = null, offset: Int = 0): Outcome<List<MediaLibraryRow>> =
        client?.library(project, query, offset) ?: fail(ErrorCode.Unreachable, "Reconnect to open your library.")

    /**
     * Ask one coding agent for something. Refusals ("That was already answered.") show as a
     * notice. So does a failure that reads like one of the connection (the computer was busy,
     * or could not be reached for this one request) when the look that follows finds the
     * agents still reachable: nothing else would say that the tap did nothing. When that look
     * does leave the connected or closed-window state, the connection's own page says it.
     */
    suspend fun agent(request: AgentRequest): Boolean = agentReply(request) != null

    /** The same, with what the computer said when it did it; null when it was not done. */
    suspend fun agentReply(request: AgentRequest): AgentReply? {
        val (result, look) = asked(request)
        if (result is Outcome.Failed) {
            val notice = Notice(Tone.Warning, result.message)
            if (phaseFor(result.code) == Phase.Connected) _state.update { it.copy(notice = notice) }
            else scope.launch {
                look.join()
                if (_state.value.reachesAgents) _state.update { it.copy(notice = notice) }
            }
        }
        return (result as? Outcome.Ok)?.value
    }

    /** The same, for a screen that says itself why it did not work. */
    suspend fun ask(request: AgentRequest): Outcome<AgentReply> = asked(request).first

    /** The answer to an agent request, and the look at the computer that follows it. */
    private suspend fun asked(request: AgentRequest): Pair<Outcome<AgentReply>, Job> = scope.async {
        val remote = runCatching { ensureClient() }.getOrNull()
            // The next look says what is wrong with the connection, on its own page.
            ?: return@async fail(ErrorCode.Unreachable, "Your computer is not reachable right now.") to lookOnce()
        val result = agents.act(remote, request)
        result to lookOnce()
    }.await()

    // Workflows. Like an agent request, neither a read nor a press needs Sovra's window.

    /**
     * Read what is on screen for as long as the caller waits. Never while the app is not on
     * screen, and not while the computer does not answer: finding it again is the work of
     * [refresh], which waits longer each time.
     *
     * An answer is read on another thread. What it changes is on the screen, so it is taken in
     * on the store's own thread, whatever the caller runs on.
     */
    suspend fun watchWorkflows(places: Collection<WorkflowPlace>): Unit = withContext(scope.coroutineContext.minusKey(Job)) {
        while (true) {
            val remote = if (foreground && _state.value.reachesAgents && _state.value.offersWorkflows != false) runCatching { ensureClient() }.getOrNull() else null
            workflows.rest(if (remote == null) WorkflowCenter.GOING_MS else workflows.tick(remote, places))
        }
    }

    suspend fun olderRuns(id: String) {
        workflows.older(client ?: return, id)
    }

    /** The person pressed something about workflows. Nothing else in the app calls this. */
    fun pressWorkflow(request: WorkflowRequest) {
        workflows.begin(request)?.let(::sendPress)
    }

    /** The person pressed **Try again** after no answer came. */
    fun tryWorkflowAgain(subject: String) {
        workflows.again(subject)?.let(::sendPress)
    }

    private fun sendPress(pressed: Pressed) {
        scope.launch {
            workflows.send(runCatching { ensureClient() }.getOrNull(), pressed)
            // The helper starts on it now.
            if (pressed.request is WorkflowRequest.ApprovePlan) lookAnew()
            if (pressed.request is WorkflowRequest.ApprovePlan || pressed.request is WorkflowRequest.DeclinePlan) {
                forceNextMessagesPoll = true
                closedPlansRead = false
            }
            lookOnce()
        }
    }

    /** The chat was read again: a plan's press that nobody answered for may be tried again. */
    private fun planSubjects(update: ChatUpdate) {
        for (plan in update.plans.values.flatMap { it.plans.items }) workflows.looked(WorkflowCenter.planPart(plan.plan))
    }

    /** Whether the chat was searched for a waiting plan since the window closed, or is being searched. */
    private var closedPlansRead = false

    /**
     * With Sovra's window closed no chat is shown, but a plan that waits in one can still be read
     * and declined. Its chat is read once when the window closes, again after an answer that was
     * lost on the way, and while a plan in it may still change.
     */
    private suspend fun readPlans(remote: RemoteClient) {
        if (_state.value.offersWorkflows != true) return
        val open = _state.value.chatUpdate.plans.values.any { message -> message.plans.items.any { it.open } }
        if (closedPlansRead && !open) return
        closedPlansRead = true
        fun <T> read(result: Outcome<T>): T? = when (result) {
            is Outcome.Ok -> result.value
            is Outcome.Failed -> {
                if (result.code != ErrorCode.InvalidRequest) closedPlansRead = false
                null
            }
        }
        val chat = _state.value.chatUpdateOf ?: read(remote.chats(1))?.open ?: return
        val update = read(remote.plansIn(chat)) ?: return
        if (retired || client !== remote || _state.value.phase != Phase.WindowClosed) return
        planSubjects(update)
        _state.update { it.copy(chatUpdate = update, chatUpdateOf = chat) }
    }

    private fun offlineLibrary() = fail(ErrorCode.Unreachable, "Reconnect to your computer and try again.")
    internal suspend fun library(query: LibraryQuery) =
        runCatching { ensureClient() }.getOrNull()?.library(query) ?: offlineLibrary()
    internal suspend fun libraryItem(item: LibraryItem, offset: Long, scope: String? = null, priority: Priority = Priority.User) =
        runCatching { ensureClient() }.getOrNull()?.libraryItem(item, offset, scope, priority) ?: offlineLibrary()
    internal suspend fun projectChats(project: String) =
        runCatching { ensureClient() }.getOrNull()?.projectChats(project) ?: offlineLibrary()

    internal suspend fun linkWork(query: LibraryQuery, item: LibraryItem, project: LibraryProject, linked: Boolean) =
        run { it.linkWork(query, item, project, linked) } ?: offlineLibrary()

    private val taskBooks = mutableMapOf<String, TaskBook>()

    /** One project's tasks, and what is being written for them. It outlives every screen that shows it. */
    internal fun tasks(project: String): TaskBook = taskBooks.getOrPut(project) {
        fun written() = _state.value.desktop?.let { storage.unsavedTasks.getOrPut(it.address.device) { mutableMapOf() } }
        TaskBook(
            scope,
            unsaved = written()?.get(project) ?: UnsavedTasks(),
            keep = { if (it.nothing) written()?.remove(project) else written()?.set(project, it) },
            known = { client?.readsBoards },
            boardsAre = { meetings.boardsAre(project, it) },
            read = { runCatching { ensureClient() }.getOrNull()?.projectBoards(project) ?: offlineLibrary() },
            send = { runCatching { ensureClient() }.getOrNull()?.mutateProjectBoard(project, it) ?: offlineLibrary() },
        )
    }

    private fun closeTasks() {
        taskBooks.values.forEach { it.close() }
        taskBooks.clear()
    }

    internal suspend fun openProjectChat(project: String, chat: String?): Boolean {
        val result = run { remote ->
            val opened = remote.openProjectChat(project, chat)
            if (opened is Outcome.Ok) {
                for (attempt in 0 until 4) {
                    val snap = (remote.inspect() as? Outcome.Ok)?.value
                    if (snap != null) {
                        _state.update { it.copy(snapshot = snap) }
                        if (snap.chatSession == opened.value && snap.chatProject == project) {
                            return@run opened
                        }
                    }
                    if (attempt < 3) kotlinx.coroutines.delay(250)
                }
            }
            opened
        } as? Outcome.Ok ?: return false
        val confirmed = _state.value.snapshot?.let {
            it.chatSession == result.value && it.chatProject == project
        } == true || kotlinx.coroutines.withTimeoutOrNull(4_000) {
            state.first { it.snapshot?.chatSession == result.value && it.snapshot.chatProject == project }
        } != null
        if (!confirmed) setNotice(Notice(Tone.Warning, "Couldn’t confirm which chat opened. Check the project on your computer."))
        return confirmed
    }

    /** The chat that a detail comes from. One of a project opens in its project, as from the project's own page. */
    internal suspend fun openDetailChat(chat: DetailChat): Boolean =
        if (chat.project != null) openProjectChat(chat.project, chat.id) else perform { openConversation(it, chat.title) }

    internal suspend fun projectNames() = (client?.meetingProjects() as? Outcome.Ok)?.value.orEmpty()

    suspend fun folders(path: String?): Outcome<FolderListing> =
        runCatching { ensureClient() }.getOrNull()?.folders(path) ?: fail(ErrorCode.Unreachable, "Your computer is not reachable right now.")

    suspend fun perform(task: suspend (RemoteClient) -> Outcome<*>): Boolean = (run { task(it) } is Outcome.Ok).also { taken ->
        // A name that was not there has been put right, or the person went on without it.
        if (taken) _state.update { if (it.notice?.text == NO_SUCH_CHOICE) it.copy(notice = null) else it }
    }

    /** What was last said about a message. The next one that is sent ends it. */
    private var saidOfMessage: Notice? = null

    /** Messages that were taken and did not come into their chat yet, oldest first, and what was said of the last one. */
    private var waiting = emptyList<WaitingMessage>()
    private var saidToWait: Notice? = null

    private val quietLooks = QuietLooks()

    /** The approved plans at the last look at their chat. */
    private var approvedSeen = emptySet<String>()

    /** Something began that the looks so far know nothing of. What was offered because of them goes too. */
    private fun lookAnew() {
        quietLooks.anew()
        _state.update { it.copy(quiet = null, wordsLeft = null) }
    }

    suspend fun send(text: String, attachmentChat: String? = null, projectDraftKey: String? = null, inChat: String? = null, projectChat: String? = null): Boolean =
        scope.async { sendHere(text, attachmentChat, projectDraftKey, inChat, projectChat) }.await()

    private suspend fun sendHere(text: String, attachmentChat: String?, projectDraftKey: String?, inChat: String?, projectChat: String?): Boolean {
        fetchingSkills?.await()
        val remote = runCatching { ensureClient() }.getOrNull() ?: return false
        cancelTimer()
        lookAnew()
        _state.update { it.copy(working = true) }
        val (result, partial) = try {
            sendChatMessage(remote, text, attachmentChat, inChat, seen = _state.value.snapshot, projectChat = projectChat)
        } finally {
            _state.update { it.copy(working = false) }
        }
        if (result is Outcome.Failed && phaseFor(result.code) == Phase.Connected) {
            saidOfMessage = Notice(if (partial) Tone.Warning else Tone.Danger, result.message)
            setNotice(saidOfMessage)
        } else if (result is Outcome.Ok) {
            burstUntilMs = System.currentTimeMillis() + BURST_DURATION_MS
            forceNextMessagesPoll = true
            // The person may have switched tabs or continued editing while we checked.
            if (projectDraftKey != null) drafts.remove(projectDraftKey, text)
            itWasTaken(result.value?.words)
            result.value?.waits?.takeIf { isSaidInTheChat(text, _state.value.skills.orEmpty()) }?.let {
                waiting = waiting + it
                saidToWait = saidOfMessage
            }
        }
        refreshAfterAction()
        return result is Outcome.Ok
    }

    /** What the computer says of a message that it took. It may not be in the chat yet, so these words do not fade. */
    private fun itWasTaken(words: String?) {
        val before = saidOfMessage
        saidOfMessage = words?.let { Notice(Tone.Info, it, stays = true) }
        if (saidOfMessage != null || (before != null && _state.value.notice == before)) setNotice(saidOfMessage)
    }

    /**
     * What became of the messages that waited in the open [chat]. The computer sends the next one in
     * the moment it is done answering. So one that is not among what was said since, while it is
     * certain that nothing is being answered there, does not wait any more, for example because the
     * answer was stopped. "It is waiting" is over then, as it is once all of them are in the chat.
     */
    private suspend fun lookAfterWaiting(remote: RemoteClient, chat: String) {
        val here = waiting.filter { it.chat == chat }
        if (here.isEmpty()) return
        val newest = (remote.newestSaid(chat, Priority.Background) as? Outcome.Ok)?.value ?: return
        val came = here.filter { it.cameInto(newest) == true }
        // Only what was looked at: another one can have been sent meanwhile.
        waiting = waiting.filter { it !in came }
        val left = if (_state.value.quiet == chat) here.filter { it.cameInto(newest) == false } else emptyList()
        val over = here.size == came.size + left.size
        _state.update { now ->
            now.copy(
                wordsLeft = if (left.isEmpty()) null else WordsLeft(chat, left.joinToString("\n\n") { it.text }),
                notice = now.notice.takeIf { !over || it != saidToWait },
            )
        }
    }

    /** The person has them back in the message box, or does not need them. Nothing is sent. */
    fun endWordsLeft() {
        val chat = _state.value.wordsLeft?.chat ?: return
        waiting = waiting.filter { it.chat != chat }
        _state.update { it.copy(wordsLeft = null) }
    }

    suspend fun stop(): Boolean = run { stopWork(it) } is Outcome.Ok

    /** Send a request to the coding helper through Code's own message box. */
    suspend fun sendCode(text: String): Boolean = scope.async {
        val remote = runCatching { ensureClient() }.getOrNull() ?: return@async false
        cancelTimer()
        _state.update { it.copy(working = true) }
        val session = _state.value.snapshot?.codeSession
        val (result, partial) = try {
            sendCodeRequest(remote, text, session)
        } finally {
            _state.update { it.copy(working = false) }
        }
        if (result is Outcome.Ok) {
            burstUntilMs = System.currentTimeMillis() + BURST_DURATION_MS
            forceNextMessagesPoll = true
            itWasTaken(result.value)
        } else if (result is Outcome.Failed && phaseFor(result.code) == Phase.Connected) {
            _state.update { it.copy(notice = Notice(if (partial) Tone.Warning else Tone.Danger, result.message)) }
        }
        refreshAfterAction()
        result is Outcome.Ok
    }.await()

    /** Open the installed workspace through the existing paired connection. */
    suspend fun openWorkspace(plugin: String): Outcome<ai.sovra.remote.protocol.PluginWorkspace> = try {
        ensureClient().openWorkspace(plugin)
    } catch (error: kotlinx.coroutines.CancellationException) { throw error }
    catch (_: Exception) { ai.sovra.remote.protocol.fail(ai.sovra.remote.protocol.ErrorCode.Unreachable, "Your computer is unavailable. Your saved workspace is kept.") }

    suspend fun workspaceMessage(workspace: ai.sovra.remote.protocol.PluginWorkspace, message: String): Outcome<kotlinx.serialization.json.JsonElement> =
        client?.workspaceMessage(workspace, message) ?: ai.sovra.remote.protocol.fail(ai.sovra.remote.protocol.ErrorCode.StaleSession, "Reconnect and reopen this workspace. Your draft is still here.")

    suspend fun groupSummary(): String? {
        val remote = client ?: return null
        return remote.groupSummary()?.takeIf { client === remote }
    }

    suspend fun connectorStatus(connector: String, skill: String): Outcome<ai.sovra.remote.protocol.ConnectorSetup> {
        val remote = client ?: return fail(ErrorCode.Unreachable, "Reconnect to check setup status.")
        val result = remote.connectorStatus(connector, skill)
        if (client !== remote) return fail(ErrorCode.StaleSession, "Connection changed. Try again.")
        if (result is Outcome.Ok) updateSkillConnector(result.value)
        return result
    }

    suspend fun installConnector(connector: String, skill: String): Outcome<ai.sovra.remote.protocol.ConnectorSetup> {
        val remote = client ?: return fail(ErrorCode.Unreachable, "Reconnect to start setup.")
        val result = remote.startConnectorSetup(connector, skill)
        if (client !== remote) return fail(ErrorCode.StaleSession, "Connection changed. Try again.")
        if (result is Outcome.Ok) updateSkillConnector(result.value)
        return result
    }

    private fun updateSkillConnector(updated: ai.sovra.remote.protocol.ConnectorSetup) {
        _state.update { current ->
            val list = current.skills ?: return@update current
            current.copy(skills = list.map { skill ->
                if (skill.name == updated.skill && skill.connector?.id == updated.id) {
                    skill.copy(connector = updated)
                } else skill
            })
        }
    }

    suspend fun refreshSkillMenu(recordsOnly: Boolean = false): Boolean {
        if (!recordsOnly && _state.value.skills == null) return fetchSkills()
        val remote = client ?: return false
        // Poll records only. The legacy fallback edits the visible composer.
        val result = remote.workspaceSkills()
        if (client !== remote || result !is Outcome.Ok) return false
        _state.update { it.copy(skills = result.value, skillsComplete = true) }
        return true
    }

    suspend fun closeWorkspace(id: Long) { client?.closeWorkspace(id) }

    /** A quiet history read: never opens the sidebar or changes its search/filter. */
    suspend fun fetchChats() {
        if (!foreground) return // nobody is looking: never connect to fill a list
        val computer = _state.value.desktop?.address?.device ?: return
        val remote = try { ensureClient() }
        catch (error: kotlinx.coroutines.CancellationException) { throw error }
        catch (_: Exception) { return }
        val result = remote.chats(MAX_DATA_PAGE)
        // A response from a previous pairing must not repopulate a forgotten computer.
        if (client !== remote || _state.value.desktop?.address?.device != computer) return
        when (result) {
            is Outcome.Ok -> _state.update { it.copy(chats = result.value, hasReadChats = true, chatsError = null) }
            is Outcome.Failed -> _state.update {
                if (remote.readsRecords == false) it.copy(chats = null, hasReadChats = true, chatsError = null)
                else it.copy(hasReadChats = true, chatsError = result.message)
            }
        }
    }

    suspend fun fetchSkills(force: Boolean = false): Boolean {
        if (_state.value.skills != null && !force) return true
        if (!foreground) return false // nobody is looking: never connect to fill a list
        fetchingSkills?.let { return it.await() }
        val job = scope.async {
            val remote = runCatching { ensureClient() }.getOrNull() ?: return@async false
            cancelTimer()
            _state.update { it.copy(working = true) }
            val result = try {
                loadSkills(remote)
            } finally {
                _state.update { it.copy(working = false) }
            }
            if (client !== remote) return@async false
            if (result is Outcome.Ok) _state.update { it.copy(skills = result.value.skills, skillsComplete = result.value.complete) }
            refreshAfterAction()
            result is Outcome.Ok
        }
        fetchingSkills = job
        return try {
            job.await()
        } finally {
            if (fetchingSkills === job) fetchingSkills = null
        }
    }

    suspend fun disconnectPhone() {
        val saved = _state.value.desktop ?: return
        if (retired || pairing || _state.value.disconnecting) return
        _state.update { it.copy(disconnecting = true) }
        try {
            closing?.join()
            val confirmed = try {
                ensureClient().disconnectPhone() == true
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (_state.value.desktop == saved) clearPairing(confirmed)
        } finally {
            _state.update { it.copy(disconnecting = false) }
        }
    }

    private fun clearPairing(confirmed: Boolean) {
        foreground = false
        kept = false
        windowWasClosed = false
        burstUntilMs = 0L
        consecutiveUnreachable = 0
        lastChatSessionForUpdate = null
        forceNextMessagesPoll = false
        waiting = emptyList()
        quietLooks.anew()
        shut(releaseHost = !storage.hasPairings())
        if (retired) return
        if (!storage.deleteDesktop()) {
            setNotice(Notice(Tone.Danger, "Couldn’t remove this computer. Check storage and try Disconnect again."))
            return
        }
        setPreferences(_state.value.preferences.copy(keepConnected = false))
        agents.reset()
        workflows.reset()
        meetings.reset()
        knowledge.reset()
        closeTasks()
        groups.reset()
        onComputerGone?.invoke()
        _state.update {
            RemoteState(
                phase = Phase.Unpaired, preferences = it.preferences,
                notice = if (confirmed) Notice(Tone.Info, "Disconnected. Scan a new code to reconnect.")
                else Notice(Tone.Warning, "Disconnected on this phone. Your computer didn’t confirm. If the phone is still listed there, choose Disconnect beside its name."),
            )
        }
    }

    /** The first-run tour has been seen (or the phone was already paired). */
    val onboarded: Boolean get() = storage.loadOnboarded() || _state.value.desktop != null

    fun setOnboarded() = storage.saveOnboarded()

    /** The tour itself was seen (pairing from a link on a fresh install skips past it). */
    val tourSeen: Boolean get() = storage.loadOnboarded()

    fun setPreferences(preferences: Preferences) {
        if (retired) return
        storage.savePreferences(preferences)
        _state.update { it.copy(preferences = preferences) }
    }

    fun setNotice(notice: Notice?) = _state.update { it.copy(notice = notice) }

    /** Answer one waiting card. The caller reads the chat again so a finished card leaves. */
    suspend fun answerApproval(chat: String, id: String, choice: String): Boolean {
        val current = _state.value
        if (current.working || current.snapshot?.chatSession != chat ||
            current.chatUpdate.approvals.none { it.id == id } || retired || pairing || current.disconnecting) return false
        val remote = client ?: return false
        cancelTimer()
        _state.update { it.copy(working = true) }
        try {
            val result = remote.answerApproval(chat, id, choice)
            if (retired || client !== remote || _state.value.snapshot?.chatSession != chat) return false
            if (result is Outcome.Ok && result.value) {
                forceNextMessagesPoll = true
                if (id.startsWith("send:") && choice == "allow_once") {
                    setNotice(Notice(Tone.Info, "Sending. Check the receipt on your computer for delivery."))
                }
                return true
            }
            setNotice(Notice(Tone.Warning, "Couldn’t confirm that choice. Check the chat on your computer before trying again."))
            return false
        } finally {
            if (client === remote) _state.update { it.copy(working = false) }
        }
    }

    fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(block = block)

    internal companion object {
        /** Well inside the 90 s after which the computer closes an idle connection. */
        const val KEPT_MS = 20_000L
        const val KEPT_MAX_MS = 10 * 60_000L
        const val BURST_REFRESH_MS = 1200L
        const val BURST_DURATION_MS = 15_000L
        const val RELAY_IDLE_REFRESH_MS = 3000L

        internal fun nextRefreshDelayMs(
            baseRefreshMs: Long,
            route: Route?,
            generating: Boolean,
            bursting: Boolean,
        ): Long = when {
            generating || bursting -> BURST_REFRESH_MS
            route == Route.Relay -> maxOf(baseRefreshMs, RELAY_IDLE_REFRESH_MS)
            else -> baseRefreshMs
        }
    }
}
