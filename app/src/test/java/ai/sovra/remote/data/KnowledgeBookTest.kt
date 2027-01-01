package ai.sovra.remote.data

import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.FolderState
import ai.sovra.remote.protocol.HitGroup
import ai.sovra.remote.protocol.KnowledgeChange
import ai.sovra.remote.protocol.KnowledgeComputer
import ai.sovra.remote.protocol.KnowledgePart
import ai.sovra.remote.protocol.KnowledgeRef
import ai.sovra.remote.protocol.KnownFolder
import ai.sovra.remote.protocol.OpenDetail
import ai.sovra.remote.protocol.OpenFolder
import ai.sovra.remote.protocol.SavedDetail
import ai.sovra.remote.protocol.textField
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Sovra knows, as every screen of the app reads, searches, writes and changes it. */
@OptIn(ExperimentalCoroutinesApi::class)
class KnowledgeBookTest {
    private val computer = KnowledgeComputer.lived()
    private val desktop = FakeDesktop().apply { onRead = computer::answer }
    private val client = desktop.client()
    private var kept: Writing = emptyMap()
    private val shelf = object : KnowledgeShelf {
        override fun read() = kept
        override fun write(unsaved: Writing) {
            kept = unsaved
        }
    }

    private fun TestScope.book() = KnowledgeBook(backgroundScope, shelf, { 1_800_000_000_000 }) { client }

    // The phone reads and writes its messages on another thread, so all waiting here is on the real clock.
    private suspend fun KnowledgeBook.until(what: String, holds: (KnowledgeState) -> Boolean): KnowledgeState =
        withContext(Dispatchers.Default) { withTimeoutOrNull(10_000) { state.first(holds) } } ?: error("$what: ${state.value}")

    private suspend fun reached(what: String, holds: () -> Boolean) = withContext(Dispatchers.Default) {
        checkNotNull(withTimeoutOrNull(10_000) { while (!holds()) delay(1) }) { what }
    }

    /** Long enough on both clocks for anything that would go out by itself. */
    private suspend fun quiet() {
        delay(60_000)
        withContext(Dispatchers.Default) { delay(50) }
    }

    /** Answers stay on their way until this is completed. */
    private fun hold() = CompletableDeferred<Unit>().also { gate -> desktop.replyDelayMs = { gate.await(); 0 } }

    private suspend fun TestScope.read() = book().also {
        it.refresh()
        it.until("home") { now -> now.home != null && !now.reading }
    }

    private suspend fun KnowledgeBook.listed(part: KnowledgePart): KnowledgeList {
        look(part)
        return until("$part") { it.list(part).read && !it.list(part).reading }.list(part)
    }

    private suspend fun KnowledgeBook.opened(ref: KnowledgeRef): OpenedItem {
        open(ref)
        return checkNotNull(until("$ref") { it.opened[ref]?.reading == false }.opened[ref])
    }

    private suspend fun KnowledgeBook.correcting(id: String, text: String): KnowledgeRef {
        val ref = KnowledgeRef(KnowledgePart.AboutYou, id)
        correct((opened(ref).item as OpenDetail).row)
        write(id, text)
        return ref
    }

    private val about = KnowledgePart.AboutYou
    private fun texts(list: KnowledgeList) = list.items.map { (it as SavedDetail).text }
    private fun lists(part: String) = computer.asked.count { it.textField("kind") == "knowledge_list" && it.textField("part") == part }

    // ---- The home page ----

    @Test fun theHomePageStaysWhileItIsReadAgainAndWhenThatFails() = runTest {
        val book = read()
        assertEquals(3, book.state.value.home!!.aboutYou.items.size)
        desktop.unreachable = true
        desktop.closeConnections()
        book.refresh()
        val failed = book.until("problem") { it.problem != null }
        assertNotNull(failed.home)
        assertFalse(failed.reading)
        // The connection is back: what failed is read again by itself.
        desktop.unreachable = false
        book.arrive()
        assertNull(book.until("home") { !it.reading }.problem)
    }

    @Test fun anOlderComputerIsNoFailure() = runTest {
        desktop.onRead = null
        val book = book()
        book.refresh()
        val state = book.until("too old") { it.tooOld }
        assertNull(state.problem)
        // Updated meanwhile.
        desktop.onRead = computer::answer
        book.refresh()
        assertFalse(book.until("home") { it.home != null }.tooOld)
    }

    @Test fun aQuietLookSaysNothingWhenItFailsAndFollowsAReading() = runTest {
        val book = read()
        book.listed(KnowledgePart.Folders)
        val receipts = KnowledgeRef(KnowledgePart.Folders, "receipts")
        book.opened(receipts)
        assertTrue(book.state.value.foldersMove)
        computer.folders.replaceAll { if (it.id == "receipts") KnowledgeComputer.Folder(it.id, it.name, "read", "180 files read") else it }
        book.glance()
        val done = book.until("read") { !it.foldersMove && (it.opened[receipts]?.item as OpenFolder).row.state == FolderState.Read }
        assertEquals("180 files read", done.list(KnowledgePart.Folders).items.map { it as KnownFolder }.first { it.id == "receipts" }.words)
        desktop.unreachable = true
        desktop.closeConnections()
        val tries = desktop.tries
        book.glance()
        reached("the quiet look") { desktop.tries > tries }
        quiet()
        assertNull(book.state.value.problem)
    }

    @Test fun aFolderThatIsOpenIsFollowedAlsoWhereNoListShowsIt() = runTest {
        computer.folders.replaceAll { KnowledgeComputer.Folder(it.id, it.name) }
        computer.folders += KnowledgeComputer.Folder("music", "Music", "reading", "1 of 9 files read")
        val book = read()
        assertFalse("the first page shows three", book.state.value.foldersMove)
        val music = KnowledgeRef(KnowledgePart.Folders, "music")
        book.opened(music)
        assertTrue(book.state.value.foldersMove)
        computer.folders.replaceAll { if (it.id == "music") KnowledgeComputer.Folder(it.id, it.name, "read", "9 files read") else it }
        book.glance()
        assertEquals("9 files read", (book.until("read") { !it.foldersMove }.opened[music]?.item as OpenFolder).row.words)
        // One that is gone is not waited for.
        computer.folders.replaceAll { if (it.id == "music") KnowledgeComputer.Folder(it.id, it.name, "reading") else it }
        book.opened(music)
        computer.folders.removeAll { it.id == "music" }
        book.glance()
        assertNotNull(book.until("gone") { !it.foldersMove }.opened[music]?.problem)
    }

    // ---- Coming back ----

    @Test fun whoeverComesBackSeesWhatChangedMeanwhileAndLosesNothing() = runTest {
        repeat(95) { computer.detail("n$it", "Number $it") }
        val book = read()
        book.listed(about)
        book.more(about)
        book.until("more") { it.list(about).items.size == 80 && !it.list(about).readingMore }
        val sister = KnowledgeRef(about, "sister")
        book.opened(sister)
        book.search("mia")
        book.until("found") { it.search.answered }
        book.write(NEW, "Likes jazz")

        computer.detail("new", "Newest of all")
        computer.correct("sister", "Mia was born in June")
        computer.waiting.clear()
        book.arrive(about, sister)
        val seen = mutableSetOf<String>()
        val now = book.until("read again") {
            if (it.reading || it.search.looking || it.list(about).reading || it.opened[sister]?.reading == true) seen += "a word about it"
            if (it.list(about).items.size < 80) seen += "a shorter list"
            it.home?.waiting == 0L && texts(it.list(about)).take(2) == listOf("Mia was born in June", "Newest of all") &&
                (it.opened[sister]?.item as OpenDetail).now == "sister+" && it.search.shown.first().title == "Mia was born in June"
        }
        assertEquals(emptySet<String>(), seen)
        assertEquals("Likes jazz", now.writing.getValue(NEW).text)
        assertTrue(computer.changes.isEmpty())

        // The computer is away after all: what is there stays, and nothing is said in the page.
        desktop.unreachable = true
        desktop.closeConnections()
        val tries = desktop.tries
        book.arrive(about, sister)
        reached("the quiet look") { desktop.tries > tries }
        quiet()
        assertEquals(now, book.state.value)
    }

    @Test fun whatIsGoneOnTheComputerLeavesTheListsToo() = runTest {
        val book = read()
        for (part in listOf(about, KnowledgePart.Folders, KnowledgePart.People)) book.listed(part)
        fun shows(now: KnowledgeState, ref: KnowledgeRef) = (now.list(ref.part).items + now.home!!.peek(ref.part)!!.items).any { it.id == ref.id }
        computer.remove("car")
        computer.folders.removeAll { it.id == "recipes" }
        computer.people.removeAll { it.id == "sam" }
        for (ref in listOf(KnowledgeRef(about, "car"), KnowledgeRef(KnowledgePart.Folders, "recipes"), KnowledgeRef(KnowledgePart.People, "sam"))) {
            assertTrue(shows(book.state.value, ref))
            book.open(ref)
            val now = book.until("$ref is gone") { !shows(it, ref) }
            assertFalse(now.reading || now.list(ref.part).reading)
        }
        assertEquals(3, book.state.value.list(about).items.size)
    }

    // ---- Lists ----

    @Test fun aLongListIsReadPageByPageAndNoRowTwice() = runTest {
        repeat(95) { computer.detail("n$it", "Number $it") }
        val book = read()
        val first = book.listed(about)
        assertEquals(40 to 99L, first.items.size to first.total)
        // Something new on top moves every row down by one.
        computer.detail("new", "Newest of all")
        book.more(about)
        book.more(about)
        val second = book.until("second") { it.list(about).items.size > 40 && !it.list(about).readingMore }.list(about)
        assertEquals(79, second.items.size)
        book.more(about)
        val last = book.until("last") { !it.list(about).readingMore && it.list(about).next == null }.list(about)
        assertEquals(99, last.items.distinctBy { it.id }.size)
        book.more(about)
        assertEquals(3, lists("about_you"))
    }

    @Test fun aListThatMovedIsReadFromItsStartAsFarAsItWasAndNobodyIsTold() = runTest {
        repeat(95) { computer.detail("n$it", "Number $it") }
        val book = read()
        book.listed(about)
        // The place is gone, and once more while the list is read again.
        computer.moved = 2
        book.more(about)
        val seen = mutableSetOf<Int>()
        val read = book.until("more") { now -> now.list(about).let { seen += it.items.size; !it.readingMore } }.list(about)
        assertEquals(80, read.items.size)
        assertNull(read.moreProblem ?: read.problem)
        // It never became shorter on the way: nobody lost their place.
        assertTrue("$seen", seen.all { it >= 40 })
        book.more(about)
        assertEquals(99, book.until("last") { it.list(about).next == null }.list(about).items.size)

        // A list that never stands still is said to be one, and what was read of it stays.
        book.listed(about)
        computer.moved = 9
        book.more(about)
        val failed = book.until("failed") { it.list(about).moreProblem != null }.list(about)
        assertEquals(40 to "This list changed. Read it again.", failed.items.size to failed.moreProblem)
    }

    @Test fun aPageThatFailsLeavesTheRowsAndCanBeAskedForAgain() = runTest {
        repeat(50) { computer.detail("n$it", "Number $it") }
        val book = read()
        book.listed(about)
        desktop.unreachable = true
        desktop.closeConnections()
        book.more(about)
        val failed = book.until("failed") { it.list(about).moreProblem != null }.list(about)
        assertEquals(40, failed.items.size)
        desktop.unreachable = false
        book.more(about)
        assertEquals(54, book.until("more") { it.list(about).next == null }.list(about).items.size)
    }

    @Test fun aListIsLookedThroughWhileTypingAndAnEmptyAnswerIsNotAnEmptyList() = runTest {
        val book = read()
        book.listed(KnowledgePart.People)
        for (typed in listOf("m", "mi", "mia ", "mia i")) {
            book.find(KnowledgePart.People, typed)
            delay(100)
        }
        val found = book.until("found") { !it.list(KnowledgePart.People).reading }.list(KnowledgePart.People)
        assertEquals(2, found.items.size)
        assertEquals(2, lists("people"))
        book.find(KnowledgePart.People, "nobody")
        val none = book.until("none") { !it.list(KnowledgePart.People).reading }.list(KnowledgePart.People)
        assertTrue(none.empty && none.words == "nobody")
        book.find(KnowledgePart.People, "")
        assertEquals(3, book.until("all") { !it.list(KnowledgePart.People).reading }.list(KnowledgePart.People).items.size)
    }

    @Test fun whatWasCorrectedIsListedOnlyWhenAskedFor() = runTest {
        computer.correct("tea", "Drinks tea with milk")
        val book = read()
        assertFalse("Drinks tea without milk" in texts(book.listed(about)))
        book.showPast(true)
        val past = book.until("past") { !it.list(about).reading }.list(about)
        assertEquals(listOf("Drinks tea without milk"), past.items.map { it as SavedDetail }.filter { !it.current }.map { it.text })
        // Coming back to the page starts with what is so now.
        assertFalse(book.listed(about).past)
    }

    // ---- Search ----

    @Test fun aSearchWaitsForTheLastLetter() = runTest {
        val book = read()
        for (typed in listOf("m", "mi", "mia")) {
            book.search(typed)
            delay(250)
            assertEquals(emptyList<String>(), computer.searched)
        }
        val found = book.until("found") { it.search.answered }.search
        assertEquals(listOf("mia"), computer.searched)
        assertEquals("Your sister Mia was born on 4 May", found.shown.first().title)
        assertEquals(6, found.shown.size)
        book.show(HitGroup.People)
        assertEquals(listOf("Mia Ito"), book.state.value.search.shown.map { it.title })
    }

    @Test fun aLateAnswerToOlderWordsIsDropped() = runTest {
        val book = read()
        val gate = hold()
        book.search("mia")
        reached("the first words") { computer.searched == listOf("mia") }
        // Typed on while the first answer is on its way: what came in between is never asked.
        book.search("kit")
        delay(400)
        book.search("kitchen")
        delay(400)
        gate.complete(Unit)
        val found = book.until("found") { it.search.answered }.search
        assertEquals(listOf("mia", "kitchen"), computer.searched)
        assertEquals(listOf("Kitchen"), found.shown.map { it.title })
    }

    @Test fun clearingTheBoxEndsTheSearchAndALateAnswerDoesNotBringItBack() = runTest {
        val book = read()
        val gate = hold()
        book.search("mia")
        reached("the words") { computer.searched.isNotEmpty() }
        book.search("")
        gate.complete(Unit)
        quiet()
        assertEquals(KnowledgeSearch(), book.state.value.search)
    }

    @Test fun aSearchThatFailsSaysSoAndIsNotNoMatch() = runTest {
        val book = read()
        desktop.unreachable = true
        desktop.closeConnections()
        book.search("mia")
        val failed = book.until("failed") { it.search.problem != null }.search
        assertFalse(failed.answered)
        desktop.unreachable = false
        book.searchAgain()
        assertEquals(6, book.until("found") { it.search.answered }.search.shown.size)
    }

    // ---- Words that are saved ----

    @Test fun somethingNewIsSavedOnceAndStandsOnTop() = runTest {
        val book = read()
        book.listed(about)
        book.write(NEW, "Likes jazz")
        assertTrue(book.state.value.unsaved.isNotEmpty())
        book.save(NEW)
        book.save(NEW)
        val saved = book.until("saved") { it.writing.isEmpty() && it.list(about).items.size == 5 && !it.list(about).reading }
        assertEquals("Likes jazz", texts(saved.list(about)).first())
        assertEquals(listOf("remember"), computer.done)
        assertEquals(KnowledgeNotice("Saved.", good = true), saved.notice)
    }

    @Test fun aCorrectionLeadsToTheNewVersionEverywhere() = runTest {
        val book = read()
        book.listed(about)
        val old = book.correcting("tea", "Drinks tea with milk")
        book.save("tea")
        val saved = book.until("saved") { it.writing.isEmpty() && it.latest(old) != old && it.opened[it.latest(old)]?.reading == false }
        assertEquals("tea+", saved.latest(old).id)
        val detail = saved.opened[saved.latest(old)]!!.item as OpenDetail
        assertEquals("Drinks tea with milk" to listOf("Drinks tea without milk"), detail.row.text to detail.earlier.map { it.text })
        assertTrue("Drinks tea with milk" in texts(saved.list(about)))
        assertFalse("Drinks tea without milk" in texts(saved.list(about)))
    }

    @Test fun aRefusalKeepsTheWordsAndSaysWhy() = runTest {
        val book = read()
        desktop.onRead = { query ->
            if (query.textField("kind") == "knowledge_change") throw FakeDesktop.Refusal("storage_unavailable", "The disk is full.") else computer.answer(query)
        }
        book.write(NEW, "Likes jazz")
        book.save(NEW)
        val refused = book.until("refused") { it.writing[NEW]?.sent == Sent.No }.writing.getValue(NEW)
        assertEquals("Likes jazz" to "The disk is full.", refused.text to refused.problem)
        assertTrue(refused.canSave)
    }

    @Test fun wordsThatAreTooLongAreNotSent() = runTest {
        val book = read()
        book.write(NEW, "é".repeat(1100))
        book.save(NEW)
        assertNotNull(book.state.value.writing.getValue(NEW).problem)
        assertEquals(0, computer.changes.size)
    }

    // ---- A lost answer ----

    @Test fun wordsWhoseAnswerWasLostAreFoundAndNotSentAgain() = runTest {
        val book = read()
        desktop.dropReplyFor = "knowledge_change"
        book.write(NEW, "Likes  jazz ")
        book.save(NEW)
        assertEquals("Saved.", book.until("found") { it.writing.isEmpty() && it.notice != null }.notice?.words)
        assertEquals(1, computer.changes.size)

        val old = book.correcting("tea", "Drinks tea with milk")
        desktop.dropReplyFor = "knowledge_change"
        book.save("tea")
        val saved = book.until("found") { it.writing.isEmpty() && it.latest(old) != old }
        assertEquals("tea+", saved.latest(old).id)
        assertEquals(2, computer.changes.size)
    }

    @Test fun wordsThatDidNotArriveAreSentAgainOnlyByThePerson() = runTest {
        val book = read()
        for (key in listOf(NEW, "tea")) {
            if (key == NEW) book.write(NEW, "Likes jazz") else book.correcting("tea", "Drinks tea with milk")
            // It is lost on the way there: the computer never does it.
            desktop.onRead = { if (it.textField("kind") == "knowledge_change") buildNothing() else computer.answer(it) }
            book.save(key)
            val lost = book.until("lost") { it.writing[key]?.sent == Sent.NotThere }.writing.getValue(key)
            assertTrue(lost.canSave && lost.unsaved)
            // Nothing goes out by itself.
            book.arrive()
            book.checkAll()
            quiet()
            assertEquals(lost, book.state.value.writing[key])
            desktop.onRead = computer::answer
            val before = computer.changes.size
            book.save(key)
            book.until("saved") { key !in it.writing }
            assertEquals(before + 1, computer.changes.size)
        }
    }

    @Test fun wordsThatDidNotArriveCanBeChangedAtOnce() = runTest {
        val book = read()
        book.write(NEW, "Likes jazz")
        desktop.onRead = { if (it.textField("kind") == "knowledge_change") buildNothing() else computer.answer(it) }
        book.save(NEW)
        val lost = book.until("lost") { it.writing[NEW]?.sent == Sent.NotThere }.writing.getValue(NEW)
        // The same words again are no other words.
        book.write(NEW, "Likes jazz")
        assertEquals(lost, book.state.value.writing[NEW])
        book.write(NEW, "Likes old jazz")
        assertEquals(UnsavedWords(text = "Likes old jazz"), book.state.value.writing[NEW])
        desktop.onRead = computer::answer
        book.save(NEW)
        book.until("saved") { it.writing.isEmpty() }
        assertEquals("Likes old jazz", computer.details.last().text)
    }

    @Test fun whatIsOnItsWayIsNotWrittenOver() = runTest {
        val book = read()
        val gate = hold()
        book.write(NEW, "Likes jazz")
        book.save(NEW)
        book.write(NEW, "Likes old jazz")
        assertEquals("Likes jazz", book.state.value.writing.getValue(NEW).text)
        gate.complete(Unit)
        book.until("saved") { it.writing.isEmpty() }
    }

    @Test fun aLostCorrectionIsNotSavedBecauseAnotherDetailSaysTheSame() = runTest {
        val book = read()
        book.correcting("tea", "The car is serviced in March")
        desktop.onRead = { if (it.textField("kind") == "knowledge_change") buildNothing() else computer.answer(it) }
        book.save("tea")
        val lost = book.until("looked up") { it.writing["tea"]?.sent != Sent.OnItsWay && it.writing["tea"]?.sent != Sent.Looking }
        assertEquals(Sent.NotThere, lost.writing["tea"]?.sent)
        assertNull(lost.notice)
    }

    private fun buildNothing() = kotlinx.serialization.json.JsonObject(emptyMap())

    @Test fun wordsNobodyKnowsAboutCanBeLookedUpLater() = runTest {
        val book = read()
        book.write(NEW, "Likes jazz")
        desktop.onRead = { query ->
            computer.answer(query).also {
                if (query.textField("kind") == "knowledge_change") desktop.unreachable = true
            }
        }
        desktop.dropReplyFor = "knowledge_change"
        book.save(NEW)
        val unsure = book.until("unsure") { it.writing[NEW]?.sent == Sent.Unsure }
        // Until then neither sent again nor dropped by a second press.
        book.save(NEW)
        assertEquals(1, computer.changes.size)
        assertTrue(unsure.unsaved.isNotEmpty())
        desktop.unreachable = false
        book.checkAll()
        book.until("found") { it.writing.isEmpty() }
        assertEquals(1, computer.changes.size)
    }

    // ---- Changed on the computer meanwhile ----

    @Test fun wordsMoveToTheVersionThatStandsNowAndBothAreShown() = runTest {
        val book = read()
        val tea = book.correcting("tea", "Drinks no tea")
        computer.correct("tea", "Drinks green tea")
        computer.correct("tea+", "Drinks white tea")
        book.save("tea")
        val changed = book.until("changed") { it.writing["tea"]?.standing == Standing.Changed }.writing.getValue("tea")
        assertEquals("Drinks no tea", changed.text)
        // Not before it was read: the person would correct what they have not seen.
        assertFalse(changed.canSave)
        book.readBefore("tea")
        assertTrue(book.state.value.writing.getValue("tea").reading)
        // They may write on meanwhile.
        book.write("tea", "Drinks no tea at all")
        val seen = book.until("read") { "tea++" in it.writing }
        val words = seen.writing.getValue("tea++")
        assertEquals("Drinks white tea" to "Drinks no tea at all", words.of!!.text to words.text)
        assertTrue(words.compares && words.canSave && !words.reading)
        // Whoever has the old one open goes along, and finds it read.
        assertEquals("tea++", seen.latest(tea).id)
        assertEquals("Drinks white tea", (seen.opened[seen.latest(tea)]?.item as OpenDetail).row.text)
        assertEquals(setOf("tea++"), seen.writing.keys)
        book.save("tea++")
        book.until("saved") { it.writing.isEmpty() }
        assertEquals("Drinks no tea at all", computer.details.last().text)
    }

    @Test fun wordsStayWhenWhatItSaysNowCannotBeRead() = runTest {
        val book = read()
        book.correcting("tea", "Drinks no tea")
        computer.correct("tea", "Drinks green tea")
        book.save("tea")
        book.until("changed") { it.writing["tea"]?.standing == Standing.Changed }
        desktop.unreachable = true
        desktop.closeConnections()
        book.readBefore("tea")
        val words = book.until("told") { it.writing["tea"]?.problem != null }.writing.getValue("tea")
        assertEquals(NOT_READ_AGAIN to "Drinks no tea", words.problem to words.text)
        assertEquals(Standing.Changed, words.standing)
        // The computer answers and cannot do it: that it says itself.
        desktop.unreachable = false
        desktop.onRead = { throw FakeDesktop.Refusal("storage_unavailable", "Not now.") }
        book.readBefore("tea")
        book.until("refused") { it.writing["tea"]?.problem == "Not now." }
        desktop.onRead = computer::answer
        book.readBefore("tea")
        assertTrue(book.until("read") { "tea+" in it.writing }.writing.getValue("tea+").canSave)
    }

    @Test fun wordsForAnOldVersionAreToldOfTheNewOneWhenItIsOpened() = runTest {
        val book = read()
        val tea = book.correcting("tea", "Drinks no tea")
        computer.correct("tea", "Drinks green tea")
        book.opened(tea)
        val words = book.state.value.writing.getValue("tea")
        assertEquals(Standing.Changed to "Drinks no tea", words.standing to words.text)
        assertEquals(0, computer.changes.size)
    }

    @Test fun wordsThatDidNotArriveAndNoLongerFitAreNotSentAsTheyWere() = runTest {
        val book = read()
        val tea = book.correcting("tea", "Drinks no tea")
        desktop.onRead = { if (it.textField("kind") == "knowledge_change") buildNothing() else computer.answer(it) }
        book.save("tea")
        book.until("lost") { it.writing["tea"]?.sent == Sent.NotThere }
        computer.correct("tea", "Drinks green tea")
        book.opened(tea)
        val words = book.state.value.writing.getValue("tea")
        assertEquals(Sent.No to Standing.Changed, words.sent to words.standing)
        book.readBefore("tea")
        assertTrue(book.until("read") { "tea+" in it.writing }.writing.getValue("tea+").canSave)
    }

    @Test fun whoeverOnlyLooksAtAnOldVersionSeesThatOneAndWhatStandsNow() = runTest {
        computer.correct("tea", "Drinks green tea")
        val book = read()
        val tea = KnowledgeRef(about, "tea")
        val old = book.opened(tea).item as OpenDetail
        assertEquals("Drinks tea without milk" to "tea+", old.row.text to old.now)
        assertEquals("nobody is led away from it", tea, book.state.value.latest(tea))
        assertNull((book.opened(KnowledgeRef(about, "tea+")).item as OpenDetail).now)
    }

    @Test fun aComputerThatDoesNotNameTheNewVersionLeavesTheWordsToBecomeANewDetail() = runTest {
        computer.namesNow = false
        val book = read()
        book.correcting("tea", "Drinks no tea")
        computer.correct("tea", "Drinks green tea")
        book.save("tea")
        book.until("changed") { it.writing["tea"]?.standing == Standing.Changed }
        book.readBefore("tea")
        val gone = book.until("gone") { it.writing["tea"]?.standing == Standing.Gone }.writing.getValue("tea")
        assertEquals(KnowledgeChange.Remember("Drinks no tea"), gone.change())
        assertFalse(gone.reading)
    }

    @Test fun wordsNeverTakeThePlaceOfOthers() = runTest {
        val book = read()
        book.correcting("tea", "Drinks no tea")
        computer.correct("tea", "Drinks green tea")
        book.correcting("tea+", "Drinks green tea at night")
        book.readBefore("tea")
        val both = book.until("read") { it.writing["tea"]?.standing == Standing.Gone }.writing
        assertEquals("Drinks no tea" to "Drinks green tea at night", both.getValue("tea").text to both.getValue("tea+").text)
    }

    @Test fun anotherCorrectionAfterALostAnswerIsNotTakenForThisOne() = runTest {
        val book = read()
        book.correcting("tea", "Drinks no tea")
        desktop.onRead = { query ->
            if (query.textField("kind") == "knowledge_change") {
                computer.correct("tea", "Drinks green tea")
                buildNothing()
            } else computer.answer(query)
        }
        book.save("tea")
        val changed = book.until("changed") { it.writing["tea"]?.standing == Standing.Changed }.writing.getValue("tea")
        assertEquals(Sent.No to "Drinks no tea", changed.sent to changed.text)
    }

    @Test fun wordsForADetailThatIsGoneCanBecomeANewOne() = runTest {
        val book = read()
        book.correcting("tea", "Drinks no tea")
        computer.details.removeAll { it.id == "tea" }
        book.save("tea")
        book.until("changed") { it.writing["tea"]?.standing == Standing.Changed }
        book.readBefore("tea")
        val gone = book.until("gone") { it.writing["tea"]?.standing == Standing.Gone }.writing.getValue("tea")
        assertEquals(KnowledgeChange.Remember("Drinks no tea"), gone.change())
        book.save("tea")
        book.until("saved") { it.writing.isEmpty() }
        assertEquals(listOf("correct", "remember"), computer.done)
    }

    @Test fun whatIsSavedAsSomethingNewLeadsToTheNewDetail() = runTest {
        for (named in listOf(true, false)) {
            computer.namesNew = named
            val book = read()
            book.listed(about)
            book.correcting("car", "The car was sold")
            computer.remove("car")
            book.save("car")
            book.until("changed") { it.writing["car"]?.standing == Standing.Changed }
            book.readBefore("car")
            book.until("gone") { it.writing["car"]?.standing == Standing.Gone }
            book.save("car")
            val saved = book.until("saved") { it.writing.isEmpty() && "The car was sold" in texts(it.list(about)) && !it.list(about).reading }
            val new = computer.details.last()
            assertEquals(SavedAsNew("car", new.id.takeIf { named }), saved.asNew)
            assertEquals("The car was sold" to true, texts(saved.list(about)).first() to saved.notice?.good)
            assertFalse("The car is serviced in March" in texts(saved.list(about)))
            book.wentToNew()
            assertNull(book.state.value.asNew)
            computer.remove(new.id)
            computer.detail("car", "The car is serviced in March")
            computer.details.removeAll { !it.current }
        }
        // Something new that took nobody's place leads nowhere.
        val book = read()
        book.write(NEW, "Likes jazz")
        book.save(NEW)
        assertNull(book.until("saved") { it.writing.isEmpty() && it.notice != null }.asNew)
    }

    // ---- Keeping the words ----

    @Test fun unsavedWordsOutliveTheApp() = runTest {
        val first = read()
        first.write(NEW, "Likes jazz")
        // Not at every letter, but soon after the last one.
        assertTrue(kept.isEmpty())
        first.correcting("tea", "Drinks no tea")
        first.correct((first.opened(KnowledgeRef(about, "car")).item as OpenDetail).row)
        advanceTimeBy(KEEP_AFTER_MS + 1)
        assertEquals(setOf(NEW, "tea"), kept.keys)
        kept = checkNotNull(decodeWriting(encodeWriting(kept)))
        val again = book()
        assertEquals("Drinks no tea", again.state.value.writing.getValue("tea").text)
        assertEquals("Drinks tea without milk", again.state.value.writing.getValue("tea").of?.text)
        // The person lets go of them.
        again.cancel("tea")
        again.write(NEW, "")
        assertTrue(kept.isEmpty() && again.state.value.writing.isEmpty())
    }

    @Test fun wordsOnTheirWayWhenTheAppEndsAreLookedUpAndNotSentAgain() = runTest {
        val first = read()
        val gate = hold()
        first.write(NEW, "Likes jazz")
        first.save(NEW)
        reached("the words") { computer.changes.size == 1 }
        first.leave()
        gate.complete(Unit)
        // Android closed the app, so they are read from its disk. Or only another computer was chosen for a while.
        for (found in listOf(checkNotNull(decodeWriting(encodeWriting(kept))), kept)) {
            kept = found
            val again = book()
            assertEquals(Sent.Unsure, again.state.value.writing.getValue(NEW).sent)
            again.checkAll()
            again.until("found") { it.writing.isEmpty() }
            assertEquals(1, computer.changes.size)
        }
    }

    @Test fun anotherComputerMeanwhileLeavesNoWordsWaitingForAnAnswerThatCannotCome() = runTest {
        // The app stays open, so its storage hands the words back as it was given them.
        val phone = storage(MemoryPreferences())
        fun chosen() = KnowledgeBook(backgroundScope, object : KnowledgeShelf {
            override fun read() = phone.loadKnowledge("aa")
            override fun write(unsaved: Writing) = phone.saveKnowledge("aa", unsaved)
        }) { client }
        val first = chosen()
        first.write(NEW, "Likes jazz")
        first.correcting("tea", "Drinks no tea")
        computer.correct("tea", "Drinks green tea")
        first.save("tea")
        first.until("changed") { it.writing["tea"]?.standing == Standing.Changed }
        // The answer is lost, and whether the words arrived is being looked up.
        val gate = CompletableDeferred<Unit>()
        desktop.dropReplyFor = "knowledge_change"
        desktop.replyDelayMs = { if (lists("about_you") > 0) gate.await(); 0 }
        first.save(NEW)
        first.until("looking") { it.writing[NEW]?.sent == Sent.Looking }
        first.readBefore("tea")
        assertTrue(first.state.value.writing.getValue("tea").reading)
        first.leave()
        gate.complete(Unit)

        val again = chosen()
        val found = again.state.value.writing
        assertEquals(Sent.Unsure, found.getValue(NEW).sent)
        assertFalse(found.getValue("tea").reading)
        again.checkAll()
        again.until("found") { NEW !in it.writing }
        again.readBefore("tea")
        assertTrue(again.until("read") { "tea+" in it.writing }.writing.getValue("tea+").canSave)
        assertEquals(1, computer.done.count { it == "remember" })
    }

    @Test fun whatIsKnownOfTheWordsOutlivesTheAppToo() {
        val of = SavedDetail("tea", "Drinks green tea", 5)
        val words = mapOf(
            "tea" to UnsavedWords(of, "Drinks no tea", compared = true, reading = true),
            // It was looked for and is not there: these are simply not saved.
            NEW to UnsavedWords(text = "Likes jazz", sent = Sent.NotThere),
        )
        val again = checkNotNull(decodeWriting(encodeWriting(words)))
        assertEquals(UnsavedWords(of, "Drinks no tea", compared = true), again["tea"])
        assertEquals(UnsavedWords(text = "Likes jazz"), again[NEW])
    }

    @Test fun aCorrectionWithNothingInItIsNotKept() = runTest {
        val book = read()
        book.correcting("tea", "Drinks tea without milk ")
        book.putDown("tea")
        assertTrue(book.state.value.writing.isEmpty())
    }

    @Test fun aTornRecordIsNone() {
        assertNull(decodeWriting("{}"))
        assertNull(decodeWriting("not json"))
    }

    // ---- Everything else that changes something ----

    @Test fun whatIsRemovedIsGoneEverywhere() = runTest {
        val book = read()
        book.listed(about)
        book.search("mia")
        book.until("found") { it.search.answered }
        book.correcting("sister", "Mia was born in May")
        book.change(KnowledgeChange.Remove("sister"))
        val gone = book.until("removed") { "sister" in it.removed && !it.list(about).reading }
        assertTrue(gone.writing.isEmpty())
        assertEquals(3, gone.list(about).items.size)
        assertTrue(gone.home!!.aboutYou.items.none { it.id == "sister" })
        assertTrue(gone.search.shown.none { it.group == HitGroup.AboutYou })
        assertEquals("Sovra no longer uses this. The words and the chat stay on your computer.", gone.notice?.words)
    }

    @Test fun whatIsRemovedStaysAmongWhatIsNoLongerUsed() = runTest {
        val book = read()
        book.listed(about)
        book.showPast(true)
        book.until("past") { it.list(about).past && !it.list(about).reading }
        book.change(KnowledgeChange.Remove("sister"))
        val done = book.until("removed") { "sister" in it.removed }
        assertEquals(listOf("sister"), done.list(about).items.map { it as SavedDetail }.filter { !it.current }.map { it.id })
        assertTrue(done.home!!.aboutYou.items.none { it.id == "sister" })
        book.opened(KnowledgeRef(about, "sister"))
        assertEquals(4, book.state.value.list(about).items.size)
    }

    @Test fun aCorrectionIsFoundUnderItsNewWords() = runTest {
        val book = read()
        book.search("mia")
        book.until("found") { it.search.answered }
        book.correcting("sister", "Mia was born in June")
        book.save("sister")
        var blank = false
        val now = book.until("new words") {
            blank = blank || it.search.looking || it.search.shown.isEmpty()
            it.search.shown.first().title == "Mia was born in June"
        }
        assertFalse(blank)
        assertEquals(KnowledgeRef(about, "sister+"), now.search.shown.first().open)
    }

    @Test fun nobodyIsToldThatNothingWaitsWhileOlderQuestionsFollow() = runTest {
        computer.mostAsked = 1
        computer.waiting += KnowledgeComputer.Waiting("w3", "Ana plays the cello")
        val book = read()
        book.listed(KnowledgePart.Waiting)
        for ((id, next) in listOf("w1" to listOf("w2"), "w2" to listOf("w3"), "w3" to emptyList())) {
            book.change(KnowledgeChange.Decide(id, yes = false))
            var early = false
            val now = book.until("after $id") { now ->
                val list = now.list(KnowledgePart.Waiting)
                early = early || list.empty && next.isNotEmpty()
                now.doing.isEmpty() && !list.reading && list.items.map { it.id } == next
            }
            assertFalse("after $id", early)
            assertEquals(next.isEmpty(), now.list(KnowledgePart.Waiting).empty)
        }
        // While it cannot be asked, that is said instead.
        computer.waiting += KnowledgeComputer.Waiting("w4", "Ana lives in Porto")
        book.listed(KnowledgePart.Waiting)
        desktop.onRead = { if (it.textField("kind") == "knowledge_list") throw FakeDesktop.Refusal("storage_unavailable", "Not now.") else computer.answer(it) }
        book.change(KnowledgeChange.Decide("w4", yes = false))
        assertEquals("Not now.", book.until("told") { it.list(KnowledgePart.Waiting).problem != null }.list(KnowledgePart.Waiting).problem)
    }

    @Test fun aLostAnswerToAnyOtherChangeIsToldAndLookedUp() = runTest {
        val book = read()
        book.listed(KnowledgePart.Waiting)
        desktop.onRead = { if (it.textField("kind") == "knowledge_change") buildNothing() else computer.answer(it) }
        book.change(KnowledgeChange.Decide("w1", yes = true))
        val told = book.until("told") { it.notice != null && it.doing.isEmpty() && !it.list(KnowledgePart.Waiting).reading }
        assertEquals(KnowledgeNotice(MAYBE_DONE, good = false), told.notice)
        assertEquals("it still waits", listOf("w1", "w2"), told.list(KnowledgePart.Waiting).items.map { it.id })
        desktop.onRead = computer::answer
        // The same press again is harmless, and the person may make it.
        book.change(KnowledgeChange.Decide("w1", yes = true))
        book.until("done") { it.notice?.good == true }
        assertEquals(1, computer.details.count { it.text == "Mia works at The Print Room" })
    }

    @Test fun whatNoLongerWaitsIsSaidSoAndNotAskedForAgain() = runTest {
        val book = read()
        book.listed(KnowledgePart.Waiting)
        // It was done, and the answer was lost.
        desktop.dropReplyFor = "knowledge_change"
        book.change(KnowledgeChange.Decide("w1", yes = true))
        val saved = book.until("saved") { it.notice != null }
        assertEquals(KnowledgeNotice(WAITS_NO_LONGER, good = false), saved.notice)
        assertEquals(listOf("w2"), saved.list(KnowledgePart.Waiting).items.map { it.id })
        assertTrue(saved.doing.isEmpty())
        assertEquals(1, computer.changes.size)
        // Somebody answered on the computer meanwhile.
        desktop.dropReplyFor = null
        computer.waiting.clear()
        desktop.onRead = {
            if (it.textField("kind") == "knowledge_change") throw FakeDesktop.Refusal("stale_observation", "This is not among what waits now.")
            else computer.answer(it)
        }
        book.change(KnowledgeChange.Decide("w2", yes = false))
        val gone = book.until("gone") { it.notice != null && it.home?.waiting == 0L }
        assertEquals(WAITS_NO_LONGER, gone.notice?.words)
        assertTrue(gone.list(KnowledgePart.Waiting).empty)
    }

    @Test fun aDecisionThatCannotBeLookedUpMayBeDone() = runTest {
        val book = read()
        book.listed(KnowledgePart.Waiting)
        desktop.onRead = { if (it.textField("kind") == "knowledge_change") buildNothing() else throw FakeDesktop.Refusal("storage_unavailable", "Not now.") }
        book.change(KnowledgeChange.Decide("w1", yes = true))
        assertEquals(MAYBE_DONE, book.until("told") { it.notice != null }.notice?.words)
    }

    @Test fun aDecisionTakesItsLineAway() = runTest {
        val book = read()
        book.listed(KnowledgePart.Waiting)
        book.change(KnowledgeChange.Decide("w2", yes = false))
        assertTrue("waiting:w2" in book.state.value.doing)
        book.change(KnowledgeChange.Decide("w2", yes = false))
        val done = book.until("done") { it.doing.isEmpty() && it.home?.waiting == 1L }
        assertEquals(listOf("w1"), done.list(KnowledgePart.Waiting).items.map { it.id })
        assertEquals(1, computer.changes.size)
    }

    @Test fun theSwitchShowsWhereItIsPutAndStaysWhereItWasWhenThatFails() = runTest {
        val book = read()
        book.change(KnowledgeChange.SetRemembering(false))
        assertEquals(false, book.state.value.switching)
        book.until("off") { it.switching == null && it.home?.remembering?.on == false }
        desktop.onRead = { query ->
            if (query.textField("kind") == "knowledge_change") throw FakeDesktop.Refusal("storage_unavailable", "Choose an AI first.") else computer.answer(query)
        }
        book.change(KnowledgeChange.SetRemembering(true))
        val refused = book.until("refused") { it.notice?.good == false && it.switching == null }
        assertEquals("Choose an AI first.", refused.notice?.words)
        assertEquals(false, refused.home?.remembering?.on)
    }

    @Test fun aFolderIsReadAgainAndStopped() = runTest {
        val book = read()
        val recipes = KnowledgeRef(KnowledgePart.Folders, "recipes")
        book.opened(recipes)
        fun state(now: KnowledgeState) = (now.opened[recipes]?.item as? OpenFolder)?.row?.state
        book.change(KnowledgeChange.ReadAgain("recipes"))
        book.until("reading") { state(it) == FolderState.Reading && it.doing.isEmpty() }
        book.change(KnowledgeChange.StopReading("recipes"))
        book.until("stopped") { state(it) == FolderState.Stopped && it.doing.isEmpty() }
        assertEquals(listOf("read_again", "stop_reading"), computer.done)
    }

    @Test fun anotherComputerStartsWithNothingOfThisOne() = runTest {
        val book = read()
        val gate = hold()
        book.search("mia")
        reached("the words") { computer.searched.isNotEmpty() }
        book.reset()
        gate.complete(Unit)
        quiet()
        assertEquals(KnowledgeState(), book.state.value)
    }
}
