package ai.sovra.remote.data

import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.desktopAddress
import ai.sovra.remote.protocol.textField
import android.content.ContextWrapper
import android.content.SharedPreferences
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

private fun fixture(name: String) = Json.parseToJsonElement(checkNotNull(WindowClosedStoreTest::class.java.getResource("/fixtures/$name")).readText()).jsonObject

/** The phone's settings file, kept in memory. */
internal class MemoryPreferences : SharedPreferences {
    private val values = mutableMapOf<String, Any?>()
    var failWrite = false

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()
    override fun getString(key: String, fallback: String?) = values[key] as? String ?: fallback
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, fallback: MutableSet<String>?) = values[key] as? MutableSet<String> ?: fallback
    override fun getInt(key: String, fallback: Int) = values[key] as? Int ?: fallback
    override fun getLong(key: String, fallback: Long) = values[key] as? Long ?: fallback
    override fun getFloat(key: String, fallback: Float) = values[key] as? Float ?: fallback
    override fun getBoolean(key: String, fallback: Boolean) = values[key] as? Boolean ?: fallback
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = mutableListOf<() -> Unit>()
        private fun put(key: String, value: Any?) = apply { changes += { values[key] = value } }
        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, value: MutableSet<String>?) = put(key, value)
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = apply { changes += { values.remove(key) } }
        override fun clear() = apply { changes += { values.clear() } }
        override fun commit(): Boolean {
            apply()
            return !failWrite
        }
        override fun apply() {
            changes.forEach { it() }
            changes.clear()
        }
    }
}

/**
 * What the person ends up seeing is decided where the app sets its phase: a closed window
 * keeps the agents, switched-off access says "Phone control is off", and a window that
 * opens again brings the pages back with nothing to do on the phone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WindowClosedStoreTest {
    // The app's own arrangement: everything the store does happens on one thread.
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    private val lifetime = SupervisorJob()

    @Before
    fun setUp() = Dispatchers.setMain(main)

    @After
    fun tearDown() {
        // No late refresh may dispatch after the test main thread is gone.
        runBlocking { lifetime.cancelAndJoin() }
        Dispatchers.resetMain()
        main.close()
    }

    private fun desktop(agents: Boolean = true) = FakeDesktop().also {
        it.paired = true
        if (agents) {
            it.onRead = { query ->
                when (query.textField("kind")) {
                    "agents" -> fixture("agents-response.json")
                    "notifications" -> fixture("notifications-response.json")
                    else -> null
                }
            }
            it.onAgent = { null }
        }
    }

    private fun memoryStorage(prefs: MemoryPreferences = MemoryPreferences()): Storage {
        val storage = Storage(object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        })
        return storage
    }

    private fun store(desktop: FakeDesktop, storage: Storage = memoryStorage()): RemoteStore {
        check(storage.saveDesktop(SavedDesktop(desktopAddress, "Work", 1)))
        return RemoteStore(storage, { desktop.transport() }, CoroutineScope(lifetime + Dispatchers.Main.immediate))
    }

    /** Wait for the computer to be asked once more, and for the answer to be taken in. */
    private suspend fun FakeDesktop.asked(what: String, after: Int) {
        withTimeout(5_000) { while (requests.drop(after).none { it == what }) delay(5) }
        delay(100)
    }

    /** The app comes to the screen and has looked at the computer once. */
    private suspend fun open(desktop: FakeDesktop, store: RemoteStore, first: String = "control:inspect") {
        val before = desktop.requests.size
        store.startLive()
        desktop.asked(first, before)
        // A whole look of its own, after whatever the first one started.
        store.pullScreen()
    }

    private fun onMain(body: suspend () -> Unit) = runBlocking(Dispatchers.Main) { body() }

    private fun closed(says: Boolean, body: suspend (FakeDesktop, RemoteStore) -> Unit) = onMain {
        val desktop = desktop().apply { windowClosed = true; saysWindowClosed = says }
        val store = store(desktop)
        try {
            open(desktop, store)
            assertEquals("says=$says", Phase.WindowClosed, store.state.value.phase)
            body(desktop, store)
        } finally {
            store.keepLive(false)
            store.stopLive()
        }
    }

    @Test
    fun projectNoticeKeepsTheOriginalDraftAndOnlyClearsOnAnAcceptedCorrection() = onMain {
        val desktop = desktop().apply { supportsAtomicSend = false }
        val store = store(desktop)
        val alert = "I couldn’t find that project. Type @ and choose a project."
        val original = "@missing add todo to order tiles"
        val corrected = "@Kitchen add todo to order tiles"
        val key = "chat:home"
        desktop.chatSession = "home"
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 500.0)
        try {
            open(desktop, store)
            store.drafts[key] = original
            desktop.onDeliver = {
                if (it.text != null) desktop.elements.removeAll { e -> e.role == "Alert" }
                if (it.key == "enter") desktop.element("notice", alert, "Alert")
            }
            // Two deliberate attempts. The same warning must still clear on correction.
            repeat(2) {
                assertEquals(false, store.send(original, projectDraftKey = key))
                assertEquals(Notice(Tone.Warning, alert), store.state.value.notice)
                assertEquals(original, store.drafts[key])
            }

            store.drafts[key] = corrected
            desktop.onDeliver = {
                if (it.text != null) desktop.elements.removeAll { e -> e.role == "Alert" }
                if (it.key == "enter") desktop.chatSession = "kitchen"
            }
            assertEquals(true, store.send(corrected, projectDraftKey = key))
            assertNull(store.state.value.notice)
            assertNull(store.drafts[key])

            store.drafts["chat:kitchen"] = corrected
            desktop.onDeliver = { if (it.key == "enter") store.drafts["chat:kitchen"] = "Newer draft" }
            assertEquals(true, store.send(corrected, projectDraftKey = "chat:kitchen"))
            assertEquals("Newer draft", store.drafts["chat:kitchen"])
            assertEquals(4, desktop.delivered.count { it.key == "enter" })
        } finally {
            store.keepLive(false)
            store.stopLive()
        }
    }

    @Test
    fun failedSwitchKeepsTheActiveComputerAndNotificationSelection() {
        val prefs = MemoryPreferences()
        val storage = memoryStorage(prefs)
        val active = SavedDesktop(desktopAddress, "Work", 1)
        val other = SavedDesktop(desktopAddress.copy(device = "ab".repeat(32)), "Home", 2)
        check(storage.saveDesktop(other))
        check(storage.saveDesktop(active))
        val selection = storage.notificationSelection()
        prefs.failWrite = true
        check(!storage.saveDesktop(other))
        assertEquals(active, storage.loadDesktop())
        assertEquals(selection, storage.notificationSelection())
        prefs.failWrite = false
        check(storage.saveDesktop(other))
        assertNull(storage.refreshDesktop(active, active.copy(name = "Office")))
        assertEquals(other, storage.loadDesktop())
    }

    @Test
    fun renameOnReconnectPreservesOtherComputersAndNotificationSelection() = onMain {
        val storage = memoryStorage()
        val other = SavedDesktop(desktopAddress.copy(device = "ab".repeat(32)), "Home", 2)
        check(storage.saveDesktop(other))
        val desktop = desktop().apply { computerName = "Home" }
        val store = store(desktop, storage)
        val selection = storage.notificationSelection()
        try {
            open(desktop, store)
            assertEquals("Home (2)", store.state.value.desktop?.name)
            assertEquals(storage.loadDesktop(), store.state.value.desktop)
            assertEquals(other, storage.savedComputers().last())
            assertEquals(selection, storage.notificationSelection())
            store.stopLive()
            desktop.computerName = null
            open(desktop, store)
            assertEquals("Home (2)", storage.loadDesktop()?.name)
            store.stopLive()
            desktop.address = other.address
            desktop.computerName = "Wrong computer"
            open(desktop, store)
            assertEquals("Home (2)", storage.loadDesktop()?.name)
            store.stopLive()
            desktop.address = null
            desktop.computerName = ""
            open(desktop, store)
            assertEquals("My computer", storage.loadDesktop()?.name)
            assertEquals(selection, storage.notificationSelection())
        } finally {
            store.stopLive()
        }
    }

    @Test
    fun cancellingPairingLeavesThePreviousSelectionReadyToReconnect() = onMain {
        val storage = memoryStorage()
        val desktop = desktop()
        val store = store(desktop, storage)
        val saved = storage.loadDesktop()
        val selection = storage.notificationSelection()
        val link = checkNotNull(javaClass.getResource("/fixtures/pairing-link.txt")).readText()
        val connecting = CompletableDeferred<Unit>()
        desktop.replyDelayMs = { op ->
            if (op == "hello") { connecting.complete(Unit); 5_000L } else 0L
        }
        val pairing = store.launch { store.pair(link, "Phone") }
        withTimeout(5_000) { connecting.await() }
        pairing.cancelAndJoin()
        assertEquals(saved, storage.loadDesktop())
        assertEquals(selection, storage.notificationSelection())
        desktop.replyDelayMs = { 0L }
        try {
            open(desktop, store)
            assertEquals(Phase.Connected, store.state.value.phase)
        } finally {
            store.stopLive()
        }
    }

    @Test
    fun snapshotSkipsAgentTextAlreadyBeingSent() = onMain {
        val desktop = desktop()
        val store = store(desktop)
        try {
            open(desktop, store)
            store.agents.message("a1", "  already sent ")
            store.agents.message("a2", "unsent")
            var writing: AgentDrafts? = null
            desktop.onAgent = {
                writing = store.agents.unsent()
                null
            }
            store.agent(AgentRequest.Send("a1", "already sent"))
            assertEquals(AgentDrafts(messages = mapOf("a2" to "unsent")), writing)
        } finally {
            store.stopLive()
        }
    }

    @Test
    fun switchingDropsTheOldSessionEvenWhenItsReadFinishesLate() = onMain {
        val storage = memoryStorage()
        val other = SavedDesktop(desktopAddress.copy(device = "ab".repeat(32)), "Personal", 2)
        check(storage.saveDesktop(other))
        val desktop = desktop().apply { computerName = "Office" }
        val store = store(desktop, storage)
        var next: RemoteStore? = null
        store.replaceSession = { next = it }
        store.drafts["chat"] = "private"
        store.agents.started(PendingStart(NewAgentForm(text = "sent"), emptyList(), null, System.currentTimeMillis()))
        store.agents.edit { it.copy(text = "new task", project = "old project", refused = "old response") }
        store.agents.message("agent", "unsent")
        val reading = CompletableDeferred<Unit>()
        desktop.replyDelayMs = { op ->
            if (op == "hello") { reading.complete(Unit); 100L } else 0L
        }
        store.startLive()
        withTimeout(5_000) { reading.await() }
        check(store.selectComputer(other.address.device))
        check(!store.selectComputer(desktopAddress.device))
        delay(200)
        assertEquals(other, storage.loadDesktop())
        assertEquals("Work", storage.savedComputers().last().name)
        val current = checkNotNull(next)
        assertEquals(other, current.state.value.desktop)
        assertNull(current.state.value.snapshot)
        assertNull(current.drafts["chat"])
        assertEquals(AgentDrafts(), current.agents.drafts.value)
        current.agents.message("agent", "different computer")
        store.agents.message("agent", "late callback")
        check(current.selectComputer(desktopAddress.device))
        val back = checkNotNull(next)
        assertEquals("private", back.drafts["chat"])
        assertEquals(
            AgentDrafts(form = NewAgentForm(text = "new task"), messages = mapOf("agent" to "unsent")),
            back.agents.drafts.value,
        )
        check(back.selectComputer(other.address.device))
        assertEquals("different computer", checkNotNull(next).agents.drafts.value.messages["agent"])
    }

    @Test
    fun leavingTheTabDuringASlowPullDoesNotStopAutomaticReconnection() = onMain {
        val desktop = desktop()
        val store = store(desktop)
        try {
            open(desktop, store)
            val reading = CompletableDeferred<Unit>()
            desktop.replyDelayMs = { op ->
                if (op == "control") {
                    reading.complete(Unit)
                    300L
                } else 0L
            }
            // The page's Compose scope goes away during the slow refresh.
            coroutineScope {
                val pull = launch { store.pullScreen() }
                withTimeout(5_000) { reading.await() }
                desktop.dropReplyFor = "inspect"
                desktop.unreachable = true
                pull.cancelAndJoin()
            }
            withTimeout(5_000) { while (store.state.value.phase != Phase.Unreachable) delay(5) }
            assertNotNull(store.state.value.snapshot)
            desktop.element("reply", "The long answer arrived", "Article")
            desktop.unreachable = false
            withTimeout(5_000) { while (store.state.value.phase != Phase.Connected) delay(5) }
            assertEquals("The long answer arrived", store.state.value.snapshot?.elements?.last()?.label)
            assertEquals(0, desktop.delivered.size)
        } finally {
            store.stopLive()
        }
    }

    @Test
    fun aClosedWindowKeepsTheAgentsAndClearsItselfWhenTheWindowOpens() {
        for (says in listOf(true, false)) closed(says) { desktop, store ->
            // Connected for the agents and the bell, with no old view and no problem to show.
            assertEquals(8, store.agents.state.value.board?.agents?.size)
            assertNotNull(store.agents.state.value.inbox)
            assertNull(store.state.value.snapshot)
            assertNull(store.state.value.detail)
            assertNull(store.state.value.progress)
            // It keeps looking on the same connection, and stays so while the window is closed.
            val hellos = desktop.requests.count { it == "hello" }
            store.pullScreen()
            assertEquals(Phase.WindowClosed, store.state.value.phase)
            assertEquals(hellos, desktop.requests.count { it == "hello" })
            // The window opens: the next look shows it, with nothing to do on the phone.
            desktop.windowClosed = false
            store.pullScreen()
            assertEquals(Phase.Connected, store.state.value.phase)
            assertNotNull(store.state.value.snapshot)
            assertEquals(hellos, desktop.requests.count { it == "hello" })
            // And it closes again.
            desktop.windowClosed = true
            store.pullScreen()
            assertEquals(Phase.WindowClosed, store.state.value.phase)
        }
    }

    @Test
    fun theNextLookComesByItself() = closed(true) { desktop, store ->
        desktop.windowClosed = false
        // Nobody pulls: the usual wait between two looks is enough.
        withTimeout(10_000) { while (store.state.value.phase != Phase.Connected) delay(20) }
        assertNotNull(store.state.value.snapshot)
    }

    @Test
    fun accessSwitchedOffWhileTheWindowWasClosedIsPhoneControlOff() {
        for (says in listOf(true, false)) closed(says) { desktop, store ->
            desktop.enabled = false
            store.pullScreen()
            assertEquals("says=$says", Phase.Disabled, store.state.value.phase)
            assertNotNull(store.state.value.detail)
            // It goes on trying, as it always did for access that is off.
            assertNotNull(store.state.value.progress)
            // The session was dropped: the next try starts from Hello.
            val before = desktop.requests.size
            store.pullScreen()
            assertEquals(Phase.Disabled, store.state.value.phase)
            assertEquals("hello", desktop.requests[before])
            // Access comes back with the window still closed: the agents are reachable again.
            desktop.enabled = true
            store.pullScreen()
            assertEquals("says=$says", Phase.WindowClosed, store.state.value.phase)
        }
    }

    @Test
    fun accessSwitchedOffFromTheStartIsPhoneControlOff() = onMain {
        val desktop = desktop().apply { enabled = false }
        val store = store(desktop)
        // Refused at the first greeting: the window is never asked about.
        open(desktop, store, first = "hello")
        assertEquals(Phase.Disabled, store.state.value.phase)
        assertNull(store.agents.state.value.board)
        store.stopLive()
    }

    @Test
    fun aComputerTooOldForAgentsShowsThePageItAlwaysDid() = onMain {
        val desktop = desktop(agents = false).apply { windowClosed = true; saysWindowClosed = false }
        val store = store(desktop)
        open(desktop, store)
        assertEquals(Phase.Disabled, store.state.value.phase)
        assertNotNull(store.state.value.detail)
        store.stopLive()
    }

    @Test
    fun comingBackToTheAppKeepsTheAgentsPage() {
        for (says in listOf(true, false)) closed(says) { desktop, store ->
            val phases = mutableListOf<Phase>()
            val watch = store.launch { store.state.collect { phases += it.phase } }
            // Another app, or the screen locked, and back.
            store.stopLive()
            assertEquals(Phase.WindowClosed, store.state.value.phase)
            open(desktop, store)
            assertEquals(Phase.WindowClosed, store.state.value.phase)
            // Never anything else in between: the page being used is not taken away.
            assertEquals("says=$says", listOf(Phase.WindowClosed), phases.distinct())
            // The window was opened meanwhile: back to the pages as usual.
            store.stopLive()
            desktop.windowClosed = false
            open(desktop, store)
            assertEquals(Phase.Connected, store.state.value.phase)
            watch.cancel()
        }
    }

    @Test
    fun stayingConnectedInTheBackgroundDoesNotForgetTheWindowIsClosed() = closed(true) { desktop, store ->
        val phases = mutableListOf<Phase>()
        val watch = store.launch { store.state.collect { phases += it.phase } }
        store.stopLive()
        // Only the notifications are read meanwhile: they say nothing about the window.
        val before = desktop.requests.size
        store.keepLive(true)
        desktop.asked("data:notifications", before)
        open(desktop, store)
        assertEquals(listOf(Phase.WindowClosed), phases.distinct())
        watch.cancel()
    }

    @Test
    fun aFailedReadInTheBackgroundDoesNotForgetTheWindowIsClosed() {
        for (says in listOf(true, false)) closed(says) { desktop, store ->
            store.stopLive()
            // The network drops for a moment while only the notifications are read.
            desktop.unreachable = true
            store.keepLive(true)
            withTimeout(5_000) { while (store.state.value.phase != Phase.Unreachable) delay(5) }
            // It is back. The notifications answer again, which says nothing about the window.
            val phases = mutableListOf<Phase>()
            val watch = store.launch { store.state.collect { phases += it.phase } }
            desktop.unreachable = false
            store.keepLive(false)
            val before = desktop.requests.size
            store.keepLive(true)
            desktop.asked("data:notifications", before)
            assertEquals("says=$says", Phase.WindowClosed, store.state.value.phase)
            // The person returns: still the closed window, and never "connected" on the way.
            open(desktop, store)
            assertEquals(Phase.WindowClosed, store.state.value.phase)
            assertEquals("says=$says", false, Phase.Connected in phases)
            // Only a look at the screen that works ends it.
            desktop.windowClosed = false
            store.pullScreen()
            assertEquals(Phase.Connected, store.state.value.phase)
            watch.cancel()
        }
    }

    @Test
    fun accessSwitchedOffInTheBackgroundEndsTheClosedWindow() = closed(true) { desktop, store ->
        store.stopLive()
        desktop.enabled = false
        store.keepLive(true)
        withTimeout(5_000) { while (store.state.value.phase != Phase.Disabled) delay(5) }
        // Switched on again, and the window opened meanwhile: the notifications answering is "connected".
        desktop.enabled = true
        desktop.windowClosed = false
        store.keepLive(false)
        val before = desktop.requests.size
        store.keepLive(true)
        desktop.asked("data:notifications", before)
        assertEquals(Phase.Connected, store.state.value.phase)
    }

    @Test
    fun aConnectionKeptOpenDoesNotSayReconnectingOnTheWayBack() = onMain {
        val desktop = desktop()
        val store = store(desktop)
        try {
            open(desktop, store)
            assertEquals(Phase.Connected, store.state.value.phase)
            // Notifications are on: the connection stays while the app is away.
            store.keepLive(true)
            store.stopLive()
            val hellos = desktop.requests.count { it == "hello" }
            val phases = mutableListOf<Phase>()
            val watch = store.launch { store.state.collect { phases += it.phase } }
            store.startLive()
            // Nothing dropped, so nothing reconnects: no banner, and no button waits.
            assertEquals(Phase.Connected, store.state.value.phase)
            assertNull(agentsAwayNote(store.state.value))
            store.pullScreen()
            assertEquals(listOf(Phase.Connected), phases.distinct())
            assertEquals(hellos, desktop.requests.count { it == "hello" })
            // The computer closed it meanwhile (an idle connection goes after 90 s): then it does say so.
            store.stopLive()
            desktop.closeConnections()
            store.startLive()
            assertEquals(Phase.Connecting, store.state.value.phase)
            watch.cancel()
        } finally {
            store.keepLive(false)
            store.stopLive()
        }
    }

    @Test
    fun anOpenWindowStillSaysReconnectingOnTheWayBack() = onMain {
        val desktop = desktop()
        val store = store(desktop)
        open(desktop, store)
        assertEquals(Phase.Connected, store.state.value.phase)
        store.stopLive()
        // The last view is not passed off as current while a new connection is made.
        store.startLive()
        assertEquals(Phase.Connecting, store.state.value.phase)
        store.stopLive()
    }

    @Test
    fun oneRefusalWithAWorkingScreenIsNeverAClosedWindow() = onMain {
        val desktop = desktop()
        val store = store(desktop)
        open(desktop, store)
        assertEquals(Phase.Connected, store.state.value.phase)
        val phases = mutableListOf<Phase>()
        val watch = store.launch { store.state.collect { phases += it.phase } }
        // One look waited too long, or phone control was switched off and on again. The
        // window is open the whole time, and the agents would answer.
        val hellos = desktop.requests.count { it == "hello" }
        desktop.refuseScreenOnce = true
        desktop.revision += 1
        store.pullScreen()
        assertEquals(Phase.Connected, store.state.value.phase)
        assertNotNull(store.state.value.snapshot)
        assertNull(store.state.value.detail)
        assertNull(store.state.value.progress)
        // The screen answered on a new session, and the tabs were never taken away.
        assertEquals(false, desktop.refuseScreenOnce)
        assertEquals(hellos + 1, desktop.requests.count { it == "hello" })
        assertEquals(listOf(Phase.Connected), phases.distinct())
        watch.cancel()
        store.stopLive()
    }

    @Test
    fun anOlderComputerWithItsWindowClosedIsNotAskedTwicePerLook() = closed(false) { desktop, store ->
        // Already known to be closed: each later look asks for the screen once, on the session it has.
        repeat(2) {
            val hellos = desktop.requests.count { it == "hello" }
            val looks = desktop.requests.count { it == "control:inspect" }
            store.pullScreen()
            assertEquals(Phase.WindowClosed, store.state.value.phase)
            assertEquals(hellos, desktop.requests.count { it == "hello" })
            assertEquals(looks + 1, desktop.requests.count { it == "control:inspect" })
        }
    }

    @Test
    fun aBlipDoesNotMakeAnOlderComputerAnswerTwicePerLook() = closed(false) { desktop, store ->
        // The network drops for a moment with the app on screen.
        desktop.unreachable = true
        desktop.closeConnections()
        store.pullScreen()
        assertEquals(Phase.Unreachable, store.state.value.phase)
        desktop.unreachable = false
        // The window was closed before and nothing said it opened: one look, as before the blip.
        val looks = desktop.requests.count { it == "control:inspect" }
        val hellos = desktop.requests.count { it == "hello" }
        store.pullScreen()
        assertEquals(Phase.WindowClosed, store.state.value.phase)
        assertEquals(looks + 1, desktop.requests.count { it == "control:inspect" })
        // One greeting for the new connection, and one more because the refusal ended its
        // session before the agents were asked. Not a third, for a second look.
        assertEquals(hellos + 2, desktop.requests.count { it == "hello" })
    }

    @Test
    fun aBusyRefusalOfAnAgentRequestIsSaid() {
        for (shut in listOf(false, true)) onMain {
            val desktop = desktop().apply { windowClosed = shut }
            val store = store(desktop)
            try {
                open(desktop, store)
                val phase = if (shut) Phase.WindowClosed else Phase.Connected
                assertEquals(phase, store.state.value.phase)
                // The computer is too busy for this one request. The look that follows works.
                desktop.agentRefusal = "busy"
                desktop.onAgent = { "Your computer is busy. Try again in a moment." }
                assertEquals(false, store.agent(AgentRequest.Stop("a1")))
                withTimeout(5_000) { while (store.state.value.notice == null) delay(5) }
                assertEquals("Your computer is busy. Try again in a moment.", store.state.value.notice?.text)
                assertEquals(phase, store.state.value.phase)
            } finally {
                store.stopLive()
            }
        }
    }

    @Test
    fun anAgentRequestRefusedBecauseAccessIsOffIsSaidByItsOwnPageOnly() = onMain {
        val desktop = desktop()
        val store = store(desktop)
        try {
            open(desktop, store)
            desktop.enabled = false
            assertEquals(false, store.agent(AgentRequest.Stop("a1")))
            withTimeout(5_000) { while (store.state.value.phase != Phase.Disabled) delay(5) }
            delay(200)
            assertNull(store.state.value.notice)
        } finally {
            store.stopLive()
        }
    }

    @Test
    fun aRefusalAboutTheRequestItselfIsSaidAtOnce() = onMain {
        val desktop = desktop()
        val store = store(desktop)
        try {
            open(desktop, store)
            desktop.onAgent = { "That was already answered." }
            assertEquals(false, store.agent(AgentRequest.Stop("a1")))
            assertEquals("That was already answered.", store.state.value.notice?.text)
        } finally {
            store.stopLive()
        }
    }

    @Test
    fun aRefusedSendNowSaysTheComputersWordsAndReadsTheAgentsAgain() = onMain {
        val desktop = desktop()
        val store = store(desktop)
        try {
            open(desktop, store)
            val words = "The messages waiting for that agent changed. Look at them again, then send."
            desktop.onAgent = { request -> if (request.textField("act") == "send_waiting") words else null }
            val before = desktop.requests.size
            assertEquals(false, store.agent(AgentRequest.SendWaiting("search", 7)))
            assertEquals(words, store.state.value.notice?.text)
            desktop.asked("data:agents", before)
        } finally {
            store.stopLive()
        }
    }

    @Test
    fun accessSwitchedOffClosesTheWayToTheAgents() = onMain {
        val desktop = desktop()
        val store = store(desktop)
        // Nothing from the computer yet: the connection has the page.
        assertEquals(true, store.state.value.connectionHasThePage)
        assertEquals(false, offersAgents(store.state.value, store.agents.state.value))
        open(desktop, store)
        withTimeout(5_000) { while (store.agents.state.value.board == null) delay(5) }
        assertEquals(false, store.state.value.connectionHasThePage)
        assertEquals(true, offersAgents(store.state.value, store.agents.state.value))
        assertNull(agentsAwayNote(store.state.value))

        desktop.enabled = false
        store.pullScreen()
        assertEquals(Phase.Disabled, store.state.value.phase)
        // Still held, and not shown: the page that says phone control is off is.
        assertNotNull(store.agents.state.value.board)
        assertEquals(true, store.state.value.connectionHasThePage)
        assertEquals(false, offersAgents(store.state.value, store.agents.state.value))
        assertEquals("Phone control is off. Close this page to see what to do.", agentsAwayNote(store.state.value))

        desktop.enabled = true
        store.pullScreen()
        assertEquals(false, store.state.value.connectionHasThePage)
        assertEquals(true, offersAgents(store.state.value, store.agents.state.value))
        store.stopLive()
    }

    @Test
    fun aClosedWindowKeepsTheWayToTheAgents() {
        for (says in listOf(true, false)) closed(says) { _, store ->
            withTimeout(5_000) { while (store.agents.state.value.board == null) delay(5) }
            assertNull(store.state.value.snapshot)
            // Nothing is wrong: no connection page, and no reason for the buttons to wait.
            assertEquals(false, store.state.value.connectionHasThePage)
            assertEquals(true, offersAgents(store.state.value, store.agents.state.value))
            assertNull(agentsAwayNote(store.state.value))
        }
    }

    @Test
    fun aComputerTooOldForAgentsStillOffersThePageThatSaysSo() = onMain {
        val desktop = desktop(agents = false)
        val store = store(desktop)
        open(desktop, store)
        withTimeout(5_000) { while (!store.agents.state.value.agentsTooOld) delay(5) }
        assertEquals(true, offersAgents(store.state.value, store.agents.state.value))
        store.stopLive()
    }
}
