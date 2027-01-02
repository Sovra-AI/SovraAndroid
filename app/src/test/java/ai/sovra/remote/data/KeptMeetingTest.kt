package ai.sovra.remote.data

import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.Meeting
import ai.sovra.remote.protocol.MeetingCard
import ai.sovra.remote.protocol.MeetingComputer
import ai.sovra.remote.protocol.MeetingDraft
import ai.sovra.remote.protocol.MeetingSummary
import ai.sovra.remote.protocol.desktopAddress
import ai.sovra.remote.ui.studioState
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Readable in a test, and still not the words themselves. */
internal object Backwards : Seal {
    override fun close(text: String) = text.reversed()
    override fun open(sealed: String) = sealed.reversed()
}

internal object Broken : Seal {
    override fun close(text: String) = error("no Keystore")
    override fun open(sealed: String) = error("no Keystore")
}

internal fun storage(prefs: SharedPreferences, seal: Seal = Backwards) = Storage(object : ContextWrapper(null) {
    override fun getSharedPreferences(name: String?, mode: Int) = prefs
}, seal)

/** "Keep for later" outlives the app, and another computer. */
@OptIn(ExperimentalCoroutinesApi::class)
class KeptMeetingTest {
    private val draft = MeetingDraft("kitchen", "visit", 3, "Site “visit” 🌷", "Line one\nAction: Call Malik", addActions = false)
    private val saved = Meeting(
        MeetingSummary("visit", "Site visit", 3, 10, 20, 2), "Line one",
        listOf(MeetingCard("Book room", 1, "Book room", "Done", true), MeetingCard("Order tiles", 2, "Tiles", "In progress", false, "2027-05-21T16:00")), 1,
    )

    private class Shelf(var kept: KeptMeeting? = null) : MeetingShelf {
        var writes = 0
        override fun read() = kept
        override fun write(kept: KeptMeeting?) { this.kept = kept; writes++ }
    }

    private val computer = MeetingComputer()
    private val desktop = FakeDesktop().apply { onRead = computer::answer }
    private val client = desktop.client()

    /** The computer's answer comes from another thread, so it is waited for and not only the clock. */
    private suspend fun MeetingNotebook.answered() { state.first { !it.busy } }

    private suspend fun CoroutineScope.written(shelf: Shelf): MeetingNotebook {
        val book = MeetingNotebook(this, shelf) { client }
        book.openProject("kitchen", "Kitchen")
        book.answered()
        book.create()
        book.edit("Site visit", "Agreed.")
        return book
    }

    // ---- What is written down ----

    @Test fun whatIsKeptIsReadBackWhole() {
        for (kept in listOf(KeptMeeting(draft), KeptMeeting(draft.copy(boardId = "design")), KeptMeeting(draft, "Kitchen", saved, unsure = true), KeptMeeting(draft, "Kitchen", saved, error = "The board is full."))) {
            assertEquals(kept, KeptMeeting.decode(kept.encode()))
        }
    }

    @Test fun whatCannotBeReadIsNothingAndNeverACrash() {
        val whole = KeptMeeting(draft, "Kitchen", saved).encode()
        for (text in listOf("", "{", "[]", "null", "{}", whole.dropLast(9), whole.replace("\"revision\":3", "\"revision\":\"x\""), whole.replace("\"kitchen\"", "\"../kitchen\""))) {
            assertNull(text, KeptMeeting.decode(text))
        }
        // Only what the computer has anyway is unreadable: the person's own words stay.
        assertEquals(KeptMeeting(draft, "Kitchen"), KeptMeeting.decode(whole.replace("in_progress", "sideways")))
    }

    // ---- The notebook and its shelf ----

    @Test fun wordsAreWrittenDownSoonAfterTheTypingStops() = runTest {
        val shelf = Shelf()
        val book = written(shelf)
        advanceTimeBy(KEEP_AFTER_MS / 2)
        book.edit(notes = "Agreed. Tiles on Monday.")
        advanceTimeBy(KEEP_AFTER_MS / 2 + 1)
        assertEquals("not for every letter", 0, shelf.writes)
        advanceTimeBy(KEEP_AFTER_MS)
        assertEquals("Agreed. Tiles on Monday.", shelf.kept!!.draft.notes)
        assertEquals("Kitchen", shelf.kept!!.name)
        assertEquals(1, shelf.writes)
        // The app leaves the screen: nothing new, so nothing is written. And then something is.
        book.keep()
        assertEquals(1, shelf.writes)
        book.edit(title = "Visit")
        book.keep()
        assertEquals("Visit", shelf.kept!!.draft.title)
        advanceUntilIdle()
        assertEquals(2, shelf.writes)
    }

    @Test fun savedOrDiscardedWordsAreNotKept() = runTest {
        val shelf = Shelf()
        var book = written(shelf)
        advanceUntilIdle()
        assertNotNull(shelf.kept)
        book.save()
        book.answered()
        assertFalse(book.state.value.unsaved)
        assertNull(shelf.kept)
        book.edit(notes = "Changed")
        advanceUntilIdle()
        assertEquals(1L, shelf.kept!!.draft.revision)
        book.back()
        assertNull(shelf.kept)
        book.answered()
        // A meeting that is only open is on the computer.
        book.read(computer.id)
        book.answered()
        advanceUntilIdle()
        assertNotNull(book.state.value.draft)
        assertNull(shelf.kept)
        book = MeetingNotebook(this, shelf) { client }
        assertNull(book.state.value.draft)
    }

    @Test fun aNewAppHasTheWordsAndTheMeetingsAroundThem() = runTest {
        val shelf = Shelf()
        written(shelf).run { save(); answered() }
        val before = MeetingNotebook(this, shelf) { client }
        before.openProject("kitchen", "Kitchen")
        before.answered()
        before.read(computer.id)
        before.answered()
        before.edit(notes = "Agreed. Tiles on Monday.")
        advanceUntilIdle()

        val book = MeetingNotebook(this, shelf) { client }
        val page = book.state.value
        assertTrue(page.unsaved)
        assertFalse("it is put away, not in the way", page.open)
        assertEquals("Agreed. Tiles on Monday.", page.draft!!.notes)
        assertEquals("the page still says Meeting and not New meeting", "Agreed.", page.saved!!.notes)
        assertNull(page.list)
        // The list comes without a word of the draft being touched, or the person having to wait.
        book.readList()
        assertFalse(book.state.value.busy)
        book.edit(title = "Visit two")
        book.state.first { it.list != null }
        assertEquals(listOf("Site visit"), book.state.value.list!!.meetings.map { it.title })
        assertEquals("Visit two", book.state.value.draft!!.title)
        book.save()
        book.answered()
        assertEquals("Visit two", computer.title)
        assertEquals(listOf("Visit two"), book.state.value.list!!.meetings.map { it.title })
        assertNull(shelf.kept)
    }

    @Test fun theWordsCanBeSavedOrDiscardedBeforeTheListIsThere() = runTest {
        val shelf = Shelf(KeptMeeting(MeetingDraft("kitchen", "new", 0, "Visit", "Agreed."), "Kitchen"))
        val book = MeetingNotebook(this, shelf) { client }
        book.save()
        book.readList()
        book.answered()
        assertEquals("Meeting saved.", book.state.value.confirmation)
        assertEquals(listOf("Visit"), book.state.first { it.list != null }.list!!.meetings.map { it.title })

        val other = MeetingNotebook(this, Shelf(KeptMeeting(MeetingDraft("kitchen", "other", 0, "Later", ""), "Kitchen"))) { client }
        other.open()
        assertTrue(other.state.value.open)
        assertEquals("Later", other.state.value.draft!!.title)
        other.back()
        other.answered()
        assertNull(other.state.value.draft)
        assertEquals("the meetings of its project, as from any other meeting", "kitchen", other.state.value.list!!.project)
    }

    @Test fun aListThatCannotBeReadSaysSoBesideTheWords() = runTest {
        val book = MeetingNotebook(this, Shelf(KeptMeeting(draft, "Kitchen"))) { null }
        book.readList()
        advanceUntilIdle()
        assertEquals("Reconnect to your computer and try again.", book.state.value.listProblem)
        assertNull(book.state.value.error)
        assertEquals(draft, book.state.value.draft)
    }

    /** The computer may have the words already. They are looked up there; nothing is sent a second time. */
    @Test fun aSaveNobodyAnsweredIsLookedUpAndNotSentAgain() = runTest {
        val shelf = Shelf()
        val book = written(shelf)
        book.save()
        assertTrue("before it is sent", shelf.kept!!.unsure)
        val again = MeetingNotebook(this, shelf) { client }
        assertTrue(again.state.value.checking)
        assertTrue(again.state.value.error!!.contains("may have saved"))
        assertFalse(again.state.value.canSave)
        book.answered()
        assertEquals(1, computer.writes.size)
        again.check()
        again.answered()
        assertEquals(1, computer.writes.size)
        assertFalse(again.state.value.unsaved)
        assertNull(shelf.kept)
    }

    @Test fun leavingAComputerKeepsItsWordsOnTheShelf() = runTest {
        val shelf = Shelf()
        val book = written(shelf)
        book.leave()
        assertNull(book.state.value.draft)
        advanceUntilIdle()
        assertEquals("Agreed.", shelf.kept!!.draft.notes)
        book.keep()
        assertNotNull(shelf.kept)
    }

    // ---- On the phone ----

    @Test fun itLiesClosedOnThePhoneUnderItsComputer() {
        val prefs = MemoryPreferences()
        val kept = KeptMeeting(draft, "Kitchen", saved)
        storage(prefs).saveMeeting("aa", kept)
        assertFalse(prefs.all.values.any { "Call Malik" in it.toString() })
        assertEquals(kept, storage(prefs).loadMeeting("aa"))
        assertNull(storage(prefs).loadMeeting("bb"))
        storage(prefs).saveMeeting("aa", null)
        assertTrue(prefs.all.isEmpty())
    }

    /** Only while the app is open, also when another computer was chosen in between. */
    @Test fun notesWithAPairingLinkAreNeverWrittenDown() {
        val prefs = MemoryPreferences()
        val phone = storage(prefs)
        phone.saveMeeting("aa", KeptMeeting(draft))
        val link = KeptMeeting(draft.copy(notes = "Join with SOVRA://remote-control?ticket=abc"), "Kitchen", saved)
        for (kept in listOf(link, KeptMeeting(draft.copy(title = "sovra://remote-control?ticket=abc")), KeptMeeting(draft, null, saved.copy(notes = link.draft.notes)))) {
            phone.saveMeeting("aa", kept)
            assertTrue("nor does the version before it come back", prefs.all.isEmpty())
            assertEquals(kept, phone.loadMeeting("aa"))
            assertNull(storage(prefs).loadMeeting("aa"))
        }
        phone.saveMeeting("aa", KeptMeeting(draft.copy(notes = "Joined")))
        assertEquals("Joined", storage(prefs).loadMeeting("aa")!!.draft.notes)
    }

    @Test fun rubbishIsDroppedAndAKeystoreThatFailsLosesNothing() {
        val prefs = MemoryPreferences()
        storage(prefs).saveMeeting("aa", KeptMeeting(draft))
        // Not now, but the next time.
        assertNull(storage(prefs, Broken).loadMeeting("aa"))
        assertEquals(draft, storage(prefs).loadMeeting("aa")!!.draft)
        // Nothing is written down open. It is there for as long as the app is.
        val shut = storage(MemoryPreferences(), Broken)
        shut.saveMeeting("aa", KeptMeeting(draft))
        assertEquals(draft, shut.loadMeeting("aa")!!.draft)
        prefs.edit().putString(prefs.all.keys.single(), "rubbish").commit()
        assertNull(storage(prefs).loadMeeting("aa"))
        assertTrue(prefs.all.isEmpty())
    }
}

/** The same through the whole store, as the app does it. */
class KeptMeetingStoreTest {
    @get:Rule internal val main = StoreThread()

    private val work = SavedDesktop(desktopAddress, "Work", 1)
    private val home = SavedDesktop(desktopAddress.copy(device = "ee".repeat(32)), "Personal", 2)
    private val desktop = FakeDesktop().apply { paired = true; onRead = MeetingComputer()::answer }

    private fun store(storage: Storage) = RemoteStore(storage, { desktop.transport() }, main.scope)
    private fun on(body: suspend () -> Unit) = runBlocking(Dispatchers.Main) { body() }

    @Test fun aPairingLinkSurvivesAnotherComputerButNotTheApp() = on {
        val prefs = MemoryPreferences()
        val storage = storage(prefs)
        check(storage.saveDesktop(home) && storage.saveDesktop(work))
        val first = store(storage)
        lateinit var next: RemoteStore
        first.replaceSession = { next = it }
        val words = "sovra://remote-control?ticket=abc"
        first.write(words)
        first.stopLive()
        assertTrue(first.selectComputer(home.address.device))
        assertTrue(next.selectComputer(work.address.device))
        assertEquals(words, next.meetings.state.value.draft!!.notes)
        assertFalse(prefs.all.values.any { "ticket" in it.toString() || "tekcit" in it.toString() })
        assertNull(store(storage(prefs)).meetings.state.value.draft)
    }

    private suspend fun RemoteStore.write(words: String) {
        startLive()
        withTimeout(5_000) { state.first { it.phase == Phase.Connected } }
        meetings.openProject("kitchen", "Kitchen")
        meetings.state.first { !it.busy }
        meetings.create()
        meetings.edit("Visit", words)
    }

    @Test fun eachComputerHasItsOwnUnsavedMeeting() = on {
        val prefs = MemoryPreferences()
        val storage = storage(prefs)
        check(storage.saveDesktop(home) && storage.saveDesktop(work))
        // The other one is switched off: its words can be gone on with all the same.
        storage.saveMeeting(home.address.device, KeptMeeting(MeetingDraft("garden", "plan", 0, "Garden", "Hedge")))
        val first = store(storage)
        lateinit var next: RemoteStore
        first.replaceSession = { next = it }
        assertNull("nothing of the other computer", first.meetings.state.value.draft)
        first.write("For work")
        assertTrue(first.selectComputer(home.address.device))
        assertEquals("Hedge", next.meetings.state.value.draft!!.notes)
        next.meetings.edit(notes = "For home")
        val second = next
        assertTrue(second.selectComputer(work.address.device))
        assertEquals("For work", next.meetings.state.value.draft!!.notes)
        assertTrue(next.meetings.state.value.unsaved)
        // Android closes the app: a new one starts with the computer that was chosen.
        next.stopLive()
        val fresh = store(storage(prefs))
        assertEquals("For work", fresh.meetings.state.value.draft!!.notes)
        assertEquals("For home", storage(prefs).loadMeeting(home.address.device)!!.draft.notes)
    }

    @Test fun removingAComputerTakesItsWordsWithIt() = on {
        val prefs = MemoryPreferences()
        val storage = storage(prefs)
        check(storage.saveDesktop(work))
        val store = store(storage)
        store.write("For work")
        store.stopLive()
        assertNotNull(storage(prefs).loadMeeting(work.address.device))
        store.disconnectPhone()
        assertNull(store.state.value.desktop)
        assertNull(storage(prefs).loadMeeting(work.address.device))
        delay(KEEP_AFTER_MS + 200)
        assertNull("nor is it written again afterwards", storage(prefs).loadMeeting(work.address.device))
    }

    /** The dark theme in the evening, or Settings: the screen is made anew, the store is not. */
    @Test fun thePlaceInProjectsBelongsToTheStore() = on {
        val storage = storage(MemoryPreferences())
        check(storage.saveDesktop(work))
        val store = store(storage)
        val state = studioState(store)
        assertSame(state, studioState(store))
        assertNotSame(state, studioState(store(storage)))
    }
}
