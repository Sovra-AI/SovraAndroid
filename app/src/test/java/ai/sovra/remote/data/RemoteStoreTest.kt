package ai.sovra.remote.data

import ai.sovra.remote.protocol.DesktopConnection
import ai.sovra.remote.protocol.DetailChat
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.Input
import ai.sovra.remote.protocol.PeerAddress
import ai.sovra.remote.protocol.PhoneTransport
import ai.sovra.remote.protocol.Route
import ai.sovra.remote.protocol.TransportFailure
import ai.sovra.remote.protocol.TransportFailureKind
import ai.sovra.remote.protocol.desktopAddress
import ai.sovra.remote.protocol.textField
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private class InMemoryPrefs : SharedPreferences {
    private val values = mutableMapOf<String, Any?>()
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
            return true
        }
        override fun apply() {
            changes.forEach { it() }
            changes.clear()
        }
    }
}

private class SpyTransport(
    private val delegate: PhoneTransport,
    private val onConnect: suspend (PeerAddress) -> DesktopConnection = { delegate.connect(it) },
    private val blockClose: CompletableDeferred<Unit>? = null,
) : PhoneTransport {
    var networkChanges = 0
    var closedCount = 0
    var relayUp = true
    var connectedDevices = mutableListOf<String>()

    override fun deviceId(): String = delegate.deviceId()

    override suspend fun connect(address: PeerAddress): DesktopConnection {
        connectedDevices += address.device
        return onConnect(address)
    }

    override suspend fun networkChanged() {
        networkChanges += 1
    }

    override fun relayConnected(): Boolean = relayUp

    override suspend fun close() {
        closedCount += 1
        blockClose?.await()
        delegate.close()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteStoreTest {
    @get:Rule internal val main = StoreThread()

    private fun storage(): Storage = Storage(object : ContextWrapper(null) {
        private val prefs = InMemoryPrefs()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    })

    private fun onMain(body: suspend () -> Unit) = runBlocking(Dispatchers.Main) { body() }

    private fun fixture(name: String) =
        Json.parseToJsonElement(checkNotNull(RemoteStoreTest::class.java.getResource("/fixtures/$name")).readText()).jsonObject

    /** The app as it starts, with [device] as its computer. */
    private fun started(device: String, storage: Storage = storage()): RemoteStore {
        check(storage.saveDesktop(SavedDesktop(PeerAddress(device, null, emptyList()), "Home", 1)))
        return RemoteStore(storage) { FakeDesktop().transport() }
    }

    @Test
    fun wordsAndroidSavedComeBackOnceAndOnlyToTheirOwnComputer() = onMain {
        val home = "aa".repeat(32)
        val work = "bb".repeat(32)
        val saved = started(home).apply {
            drafts["chat:garden"] = "Plan the garden"
            drafts["code:shop"] = "Make the logo larger"
        }.wordsToSave()

        val again = started(home)
        again.shows(saved)
        assertEquals(mapOf("chat:garden" to "Plan the garden", "code:shop" to "Make the logo larger"), again.drafts.toMap())
        // It was sent, and then Android made only the page anew from the same.
        again.drafts.remove("chat:garden")
        again.shows(saved)
        assertEquals(setOf("code:shop"), again.drafts.keys)

        val other = started(work)
        other.shows(saved)
        assertEquals(emptyMap<String, String>(), other.drafts.toMap())
        // An app that showed its screens without anything saved knows better too.
        val shown = started(home)
        shown.shows()
        shown.shows(saved)
        assertEquals(emptyMap<String, String>(), shown.drafts.toMap())
    }

    private fun atAChat(body: suspend (FakeDesktop, RemoteStore) -> Unit) = onMain {
        val storage = storage()
        check(storage.saveDesktop(SavedDesktop(desktopAddress, "Work", 1)))
        val desktop = FakeDesktop().apply { paired = true; chatSession = "home"; element("c1", "Open conversation New tiles", "Button", 593.0) }
        val store = RemoteStore(storage, { desktop.transport() }, main.scope)
        try {
            store.startLive()
            withTimeout(5_000) { while (store.state.value.snapshot == null) delay(10) }
            body(desktop, store)
        } finally {
            store.stopLive()
        }
    }

    @Test
    fun theChatOfADetailOpensInItsProjectByBothIds() = atAChat { desktop, store ->
        // The name is also that of an ordinary chat. That one is not touched.
        assertTrue(store.openDetailChat(DetailChat("chat-7", "New tiles", "kitchen")))
        assertEquals(listOf(Input("open_project_chat", "chat-7")), desktop.delivered)
        assertEquals("kitchen" to "chat-7", store.state.value.snapshot?.let { it.chatProject to it.chatSession })
        assertEquals(null, store.state.value.notice)
    }

    @Test
    fun theChatOfADetailWithoutAProjectOpensByItsName() = atAChat { desktop, store ->
        assertTrue(store.openDetailChat(DetailChat("chat-7", "New tiles")))
        assertEquals(listOf(Input("click", "c1")), desktop.delivered)
        assertTrue("control:open_project_chat" !in desktop.requests)
    }

    @Test
    fun aProjectChatThatIsRefusedIsSaidInTheComputersWordsAndNothingMoves() = atAChat { desktop, store ->
        desktop.refusesProjectChat = "Finish the meeting first."
        assertEquals(false, store.openDetailChat(DetailChat("chat-7", "New tiles", "kitchen")))
        assertEquals("Finish the meeting first.", store.state.value.notice?.text)
        assertEquals(1, desktop.requests.count { it == "control:open_project_chat" })
        // Nor is the chat looked for by its name instead.
        assertEquals(emptyList<Input>(), desktop.delivered)
        assertEquals(null to "home", store.state.value.snapshot?.let { it.chatProject to it.chatSession })
    }

    @Test
    fun transportHostReusesWarmEndpointAcrossComputerSwitchesWithoutBlockingOnDeadComputer() = onMain {
        val storage = storage()
        val deadDevice = "aa".repeat(32)
        val healthyDesktop = FakeDesktop().apply {
            paired = true
            address = desktopAddress
            // Something is still being answered when the test ends. It has to end with the scope
            // the first store was given, also when it belongs to the store that replaced it.
            replyDelayMs = { op -> if (op.startsWith("control")) 0 else 60 }
        }
        val healthy = SavedDesktop(desktopAddress, "Healthy", 1)
        val dead = SavedDesktop(PeerAddress(deadDevice, null, listOf("127.0.0.1:2")), "Dead", 2)
        check(storage.saveDesktop(healthy))
        check(storage.saveDesktop(dead))

        val baseTransport = healthyDesktop.transport()
        val created = mutableListOf<SpyTransport>()
        val deadGate = CompletableDeferred<Unit>()
        val host = TransportHost { _ ->
            SpyTransport(
                delegate = baseTransport,
                onConnect = { addr ->
                    if (addr.device == deadDevice) {
                        deadGate.await()
                        throw TransportFailure(TransportFailureKind.Unreachable, "offline")
                    }
                    baseTransport.connect(addr)
                },
            ).also { created += it }
        }

        val initial = RemoteStore(storage, host::acquire, main.scope, host)
        var current: RemoteStore = initial
        initial.replaceSession = { next ->
            current = next
            next.replaceSession = initial.replaceSession
        }

        // Start connecting to the dead computer, then immediately switch to the healthy one.
        initial.startLive()
        delay(20)
        assertTrue(initial.selectComputer(healthy.address.device))

        // Healthy computer connects quickly on the exact same warm endpoint without waiting on deadGate.
        current.startLive()
        withTimeout(2_000) {
            while (current.state.value.phase != Phase.Connected) delay(10)
        }
        assertEquals(1, created.size)
        assertEquals(0, created.single().closedCount)
        assertEquals(healthy, current.state.value.desktop)

        deadGate.complete(Unit)
        current.stopLive()
    }

    @Test
    fun networkChangeCallsEndpointRefreshAndSkipsBackoff() = onMain {
        val storage = storage()
        val desktop = FakeDesktop().apply {
            paired = true
            unreachable = true
            onRead = { query ->
                when (query.textField("kind")) {
                    "agents" -> fixture("agents-response.json")
                    "notifications" -> fixture("notifications-response.json")
                    else -> null
                }
            }
        }
        val spy = SpyTransport(desktop.transport())
        val host = TransportHost { spy }
        check(storage.saveDesktop(SavedDesktop(desktopAddress, "Work", 1)))
        val store = RemoteStore(storage, host::acquire, main.scope, host)
        try {
            store.startLive()
            withTimeout(2_000) {
                while (store.state.value.phase != Phase.Unreachable) delay(10)
            }
            // Wait long enough to sit in backoff, then restore desktop and signal network change.
            val changesBefore = spy.networkChanges
            desktop.unreachable = false
            store.onNetworkChanged()
            withTimeout(2_000) {
                while (store.state.value.phase != Phase.Connected) delay(10)
            }
            assertTrue(spy.networkChanges > changesBefore)
        } finally {
            store.stopLive()
        }
    }

    @Test
    fun unreachableRefreshesBeforeRebindingAfterTwoFailuresOrRelayDown() = onMain {
        val storage = storage()
        val desktop = FakeDesktop().apply { paired = true; unreachable = true }
        val spies = mutableListOf<SpyTransport>()
        val host = TransportHost { SpyTransport(desktop.transport()).also { spies += it } }
        check(storage.saveDesktop(SavedDesktop(desktopAddress, "Work", 1)))
        val store = RemoteStore(storage, host::acquire, main.scope, host)
        try {
            // 1st unreachable while relay is connected: refresh endpoint, keep it warm.
            store.startLive()
            withTimeout(2_000) {
                while (store.state.value.phase != Phase.Unreachable) delay(10)
            }
            assertEquals(1, spies.size)
            assertEquals(1, spies[0].networkChanges)
            assertEquals(0, spies[0].closedCount)

            // 2nd consecutive unreachable: invalidate and close the endpoint.
            store.retryNow()
            withTimeout(2_000) {
                while (spies[0].closedCount == 0) delay(10)
            }
            assertEquals(1, spies[0].closedCount)

            // Next try binds a new endpoint; if relay is down, invalidate on the very first unreachable.
            store.retryNow()
            withTimeout(2_000) {
                while (spies.size < 2) delay(10)
            }
            spies[1].relayUp = false
            withTimeout(2_000) {
                while (spies[1].closedCount == 0) delay(10)
            }
            assertEquals(1, spies[1].closedCount)
        } finally {
            store.stopLive()
        }
    }

    @Test
    fun adaptivePollingUsesBurstAndRelayIntervalsAndSkipsRedundantMessages() = onMain {
        assertEquals(RemoteStore.BURST_REFRESH_MS, RemoteStore.nextRefreshDelayMs(2000L, Route.Relay, generating = false, bursting = true))
        assertEquals(RemoteStore.BURST_REFRESH_MS, RemoteStore.nextRefreshDelayMs(2000L, Route.Direct, generating = true, bursting = false))
        assertEquals(RemoteStore.RELAY_IDLE_REFRESH_MS, RemoteStore.nextRefreshDelayMs(2000L, Route.Relay, generating = false, bursting = false))
        assertEquals(2000L, RemoteStore.nextRefreshDelayMs(2000L, Route.Direct, generating = false, bursting = false))

        val storage = storage()
        var messageReads = 0
        val desktop = FakeDesktop().apply {
            paired = true
            namesViews = true
            chatSession = "chat-1"
            onRead = { query ->
                when (query.textField("kind")) {
                    "messages" -> {
                        messageReads += 1
                        buildJsonObject { put("messages", kotlinx.serialization.json.JsonArray(emptyList())) }
                    }
                    else -> null
                }
            }
        }
        check(storage.saveDesktop(SavedDesktop(desktopAddress, "Work", 1)))
        val store = RemoteStore(storage, { desktop.transport() }, main.scope)
        try {
            store.startLive()
            withTimeout(2_000) {
                while (store.state.value.phase != Phase.Connected) delay(10)
            }
            delay(50)
            assertEquals(1, messageReads)

            // An unchanged inspect with nothing generating skips redundant messages poll.
            store.refresh()
            assertEquals(1, desktop.unchangedReplies)
            assertEquals(1, messageReads)

            // After sending a message, burst polling fetches messages even if inspect looks unchanged.
            assertTrue(store.send("Hello!"))
            withTimeout(2_000) {
                while (messageReads < 2) delay(10)
            }
            assertTrue(messageReads >= 2)
        } finally {
            store.stopLive()
        }
    }
}
