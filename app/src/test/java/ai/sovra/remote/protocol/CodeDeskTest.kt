package ai.sovra.remote.protocol

import ai.sovra.remote.protocol.CodeWindow.Carried
import ai.sovra.remote.protocol.CodeWindow.Live
import ai.sovra.remote.protocol.CodeWindow.Page
import ai.sovra.remote.protocol.CodeWindow.Pane
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val ELSEWHERE = listOf(Page.Git, Page.Sessions, Page.NewSession)

/** How wide the computer's window is: whether the list stands beside the page, and whether it does beside the sessions. */
private val WINDOWS = listOf(false to true, false to false, true to false)

private const val RUNS = "localhost:5173"
private const val BOARD = "Pi 5 · pi@kitchen.local"

/** What can have the conversation's place on the page of its session, and what the phone says of it. */
private class Cover(val words: String, val small: Boolean, val large: Boolean = true, val open: CodeWindow.() -> Unit)

private val COVERS = listOf(
    Cover("your project running", small = true) { live = Live.Beside; runs = RUNS },
    Cover("your project running", small = true) { live = Live.Full; runs = RUNS },
    Cover("your project running", small = true) { live = Live.Beside },
    Cover("your project running", small = false) { live = Live.Full; runs = RUNS },
    Cover("your project running", small = false, large = false) { live = Live.Full; runs = RUNS },
    Cover("the pins of your board", small = true) { pane = Pane.Pins; pins = true },
    Cover("the pins of your board", small = false) { pane = Pane.Pins; pins = true; live = Live.Beside; runs = RUNS },
    Cover("a file", small = true) { pane = Pane.File },
    Cover("a file", small = true) { pane = Pane.File; live = Live.Beside; runs = RUNS },
    Cover("a file", small = false) { pane = Pane.File; live = Live.Beside; runs = RUNS },
    Cover("this project’s files", small = true) { files = true },
    Cover("this project’s files", small = true) { files = true; pane = Pane.File; live = Live.Beside; runs = RUNS },
)

private fun Cover.window(page: Page = Page.Session, list: Boolean? = false, carried: Carried? = null) = CodeWindow(page, small, listOpen = list, large = large, carried = carried).also {
    it.open()
    it.board = BOARD
    it.draw()
}

/** A part of the project: the way to it, whether the computer shows it, and how it is closed there when the person leaves it. */
private class Part(
    val name: String, val way: suspend (RemoteClient, CodeWayBack) -> Outcome<InspectResult>, val shows: (CodeScreen) -> Any?, val close: (suspend (RemoteClient) -> Outcome<Unit>)? = null,
)

private val PARTS = listOf(
    Part("files", ::showCodeFiles, { it.files }),
    Part("review", ::openCodeReview, { it.review }, ::closeCodeReview),
    Part("more", ::openCodeMore, { it.more }) { closeCodeMore(it, chooser = false, modes = false) },
    Part("where it runs", ::openCodeConnect, { it.whereRuns }, ::closeCodeConnect),
)

private fun says(result: Outcome<InspectResult>) = when (result) {
    is Outcome.Failed -> "FAILED ${result.message}"
    is Outcome.Ok -> codeScreen(result.value).let { if (it?.conversation != null) "talk" else if (it?.start != null) "start(${it.start.request})" else "elsewhere" }
}

/** What the phone keeps from one way to the next, as the page of Code does. */
private class Phone(val desk: CodeWindow, val line: CodeWire = CodeWire(desk)) {
    val client = line.client()
    var visit = CodeVisit()
    var back = CodeWayBack()

    suspend fun goes(ask: CodeAsk = CodeAsk.Came, way: suspend (RemoteClient, CodeWayBack) -> Outcome<InspectResult> = { client, back -> showCodeConversation(client, stays = visit.left != null && !back.opens, back) }): Outcome<InspectResult> {
        visit = visit.look(desk.screen(), desk.fake.codeSession)
        back = CodeWayBack(ask, visit.startedFor) { visit = visit.copy(startedFor = it) }
        val result = way(client, back)
        if (back.astray) visit = visit.strayed(desk.fake.codeSession, back.front)
        desk.draw()
        visit = visit.look(desk.screen(), desk.fake.codeSession)
        return result
    }
}

/** The way back against a window that turns its pages exactly as the computer's does. Each rule is named in `way-back.md`. */
class CodeDeskTest {
    @Test
    fun theWindowItselfDoesWhatTheComputerDoes() {
        for (small in listOf(true, false)) {
            val desk = CodeWindow(Page.Git, small = small, large = false, listOpen = true)
            assertNotNull(desk.screen().projects?.startNew)
            assertEquals(small, desk.screen().projects?.close != null)
            desk.press("new")
            assertNotNull(desk.screen().start)
            desk.carry("A shop")
            val start = checkNotNull(desk.screen().start)
            assertEquals("A shop", start.request)
            assertEquals(CodeWaits.Request, start.waits)
            assertTrue(start.sends)
            assertNotNull(start.keepWorking)
            desk.press("projects")
            desk.press("new")
            assertNotNull(desk.screen().conversation)
            assertEquals(mapOf(WINDOW_SESSION to "A shop"), desk.boxes)
            assertTrue(desk.sent.isEmpty())
        }
    }

    @Test
    fun test15TheWindowItselfCoversTheConversationAsTheComputerDoes() = runTest {
        for (cover in COVERS) assertNull(cover.words, cover.window().screen().conversation)
        // With room they stand beside it.
        for (open in listOf<CodeWindow.() -> Unit>({ files = true }, { pane = Pane.File }, { pane = Pane.Pins }, { live = Live.Beside }, { files = true; live = Live.Beside }))
            assertNotNull(CodeWindow(Page.Session).apply { open(); draw() }.screen().conversation)

        // The running page makes room for what is opened after it, and goes where there is none.
        val wide = CodeWindow(Page.Session).apply { live = Live.Full; draw() }
        wide.press("more-btn")
        assertEquals(Live.Beside, wide.live)
        assertNotNull(wide.screen().more)
        val low = CodeWindow(Page.Session, small = true).apply { live = Live.Beside; draw() }
        low.press("more-btn")
        assertEquals(Live.Closed, low.live)
        // More does not show over what covers the conversation.
        val covered = CodeWindow(Page.Session, small = true).apply { pane = Pane.File; draw() }
        covered.press("more-btn")
        assertNull(covered.screen().more)
        covered.press("pane-back")
        assertNotNull(covered.screen().more)

        // What a phone may not press is refused with the reason, and does nothing.
        for ((target, words) in listOf("see" to "See your project running on the computer.", "live-browser" to "Open the page on the computer.", "live-start" to "Start your project on the computer.")) {
            val desk = CodeWindow(Page.Session).apply { live = if (target == "see") Live.Closed else Live.Beside; runs = RUNS.takeIf { target != "live-start" }; draw() }
            val button = desk.fake.elements.first { it.target == target }
            val answer = desk.client().act(Intent.Click(button.ref())) as Outcome.Failed
            assertEquals(ErrorCode.InvalidRequest, answer.code)
            assertEquals(words, answer.message)
            assertEquals(listOf(target), desk.declined)
        }
    }

    /** What covers it goes away again, alone and over each other, with the list over them or beside. */
    @Test
    fun test8WhatCoversTheConversationGoesAwayAgain() = runTest {
        for ((at, cover) in COVERS.withIndex()) for (list in listOf(false, true)) {
            val desk = cover.window(list = list)
            val phone = Phone(desk)
            val name = "$at ${cover.words} small=${cover.small} list=$list"
            val shows = if (list && cover.small) "your projects" else cover.words
            val instead = codeInstead(desk.screen(), phone.visit, null, false, WINDOW_SESSION)
            assertEquals(name, CodeInstead("Your computer is showing $shows.", CodeInsteadButton.Back), instead)
            assertEquals("$name ${desk.pressed}", "talk", says(phone.goes()))
            assertTrue("$name ${desk.pressed}", desk.pressed.size <= 4 && desk.declined.isEmpty())
            // The list that stood beside it stays.
            assertEquals(name, list && !cover.small, desk.listShown)
            // The project goes on running.
            assertEquals(name, if (cover.window().runs != null) RUNS else null, desk.runs)
        }
    }

    /** They are still there when the page of the session comes back from another one. */
    @Test
    fun test8AlsoAfterAPageOfItsOwn() = runTest {
        for ((at, cover) in COVERS.withIndex()) for (page in ELSEWHERE) for (list in listOf(false, true)) {
            val desk = cover.window(page, list)
            val result = Phone(desk).goes()
            assertEquals("$at $page ${cover.words} small=${cover.small} list=$list ${says(result)} ${desk.pressed}", "talk", says(result))
        }
    }

    @Test
    fun test8OpenOnASessionFindsTheWay() = runTest {
        for ((at, cover) in COVERS.withIndex()) for (session in listOf(WINDOW_SESSION, "session-9", "session-8")) {
            val desk = cover.window()
            desk.opened(session)
            assertEquals("$at ${cover.words} $session ${desk.pressed}", "talk", says(Phone(desk).goes(CodeAsk.Opened(session))))
        }
    }

    /**
     * A newer computer brings the session that a phone opens in front by itself. The conversation shows
     * already then, and a press would only turn the page away from it. A small window keeps what covers it.
     */
    @Test
    fun afterOpenNothingIsPressedWhereTheConversationShowsAlready() = runTest {
        for (small in listOf(true, false)) for (page in Page.entries) for (session in listOf(WINDOW_SESSION, "session-8")) for (list in listOf(false, true)) {
            val desk = CodeWindow(page, small, large = false, listOpen = list).apply { bringsOpened = true }
            desk.opened(session)
            val name = "small=$small $page $session list=$list"
            assertNotNull(name, desk.screen().conversation)
            assertEquals(name, "talk", says(Phone(desk).goes(CodeAsk.Opened(session))))
            assertTrue("$name ${desk.pressed}", desk.fake.delivered.isEmpty())
            assertEquals(name, Page.Session, desk.page)
        }
    }

    /** The phone can look before the computer turned its page, also when that session was the open one all along. */
    @Test
    fun aPageThatTheComputerTurnsItselfMeanwhileEndsAtTheConversationToo() = runTest {
        for (small in listOf(true, false)) for (page in listOf(Page.Git, Page.Sessions, Page.NewSession, Page.Start)) for (session in listOf(WINDOW_SESSION, "session-8")) for (late in 0 until 14) {
            val desk = CodeWindow(page, small, large = false).apply { bringsOpened = true }
            val phone = Phone(desk)
            phone.line.before = { if (it == late) desk.opened(session) }
            val result = phone.goes(CodeAsk.Opened(session))
            val name = "small=$small $page $session late=$late ${says(result)} ${desk.pressed}"
            assertEquals(name, "talk", says(result))
            assertEquals(name, Page.Session, desk.page)
            if (session != WINDOW_SESSION) assertTrue("Nothing is pressed for a session that is not named yet: $name", desk.pressed.isEmpty())
        }
    }

    @Test
    fun test8EveryPartFindsTheWay() = runTest {
        for ((at, cover) in COVERS.withIndex()) for (part in PARTS) for (list in listOf(false, true)) {
            val desk = cover.window(list = list)
            val phone = Phone(desk)
            val result = phone.goes(way = part.way)
            val name = "$at ${part.name} over ${cover.words} small=${cover.small} list=$list ${says(result)} ${desk.pressed}"
            assertNotNull(name, part.shows(desk.screen()))
            assertTrue(name, desk.declined.isEmpty())
            // And back from it.
            part.close?.invoke(phone.client)
            assertNull(name, desk.strip)
            assertEquals(name, "talk", says(phone.goes()))
        }
    }

    /** The files, a file or the running page can have the place of the message box that takes the request. */
    @Test
    fun test8AProjectForTheRequestAlsoShowsTheConversation() = runTest {
        for ((at, cover) in COVERS.withIndex()) for (keep in listOf(true, false)) {
            val desk = cover.window(Page.Start, carried = Carried("A shop"))
            val client = desk.client()
            val result = if (keep) pressOnStart(client, checkNotNull(desk.screen().start?.keepWorking).element.ref()) else openCodeFolder(client, "/home/sam/bulbs")
            val name = "$at ${cover.words} keep=$keep $result ${desk.pressed}"
            assertTrue(name, result is Outcome.Ok)
            assertEquals(name, mapOf((if (keep) WINDOW_SESSION else CodeWindow.NEW_SESSION) to "A shop"), desk.sent)
            assertNotNull(name, desk.screen().conversation)
        }
    }

    /** A folder starts a session of its own, and that one shows. */
    @Test
    fun test15AFolderThatIsOpenedShowsItsSession() = runTest {
        val desk = CodeWindow(Page.Start)
        val phone = Phone(desk)
        phone.visit = phone.visit.chose(projectAt("/home/sam/pottery"), WINDOW_SESSION)
        assertTrue(openCodeFolder(phone.client, "/home/sam/pottery") is Outcome.Ok)
        assertEquals(Page.Session, desk.page)
        assertEquals(CodeWindow.NEW_SESSION, desk.fake.codeSession)
        phone.visit = phone.visit.look(desk.screen(), desk.fake.codeSession)
        assertNull("It is not held back", phone.visit.left)
        assertEquals("pottery", codeOpenProject(desk.screen(), null, desk.fake.codeSession)?.name)
    }

    /** A board is what the session gets with the request, also when there are words. */
    @Test
    fun testH5AnOpenDoesNotGoPastARequestForABoard() = runTest {
        for (small in listOf(true, false)) for (words in listOf("", "A garden light")) for (session in listOf(WINDOW_SESSION, "session-8")) for (choose in listOf(true, false)) {
            val desk = CodeWindow(Page.Start, small, large = false, carried = Carried(words, board = true))
            val phone = Phone(desk)
            if (choose) {
                phone.visit = phone.visit.chose(CodeOpenProject("Garden"), WINDOW_SESSION)
                assertTrue(openCodeProject(phone.client, "Garden") is Outcome.Ok)
            }
            desk.opened(session)
            val result = phone.goes(CodeAsk.Opened(session))
            val name = "small=$small words=$words session=$session chosen=$choose ${says(result)} ${desk.pressed}"
            assertEquals(name, "FAILED $PLACE_FIRST", says(result))
            assertEquals(name, Page.Start, desk.page)
            assertTrue(name, desk.boards.isEmpty() && desk.boxes.isEmpty() && desk.sent.isEmpty() && desk.carried != null)
        }
    }

    /** More that was asked for comes when the person has left it here already. */
    @Test
    fun test12MoreThatComesLateIsClosed() = runTest {
        for (small in listOf(true, false)) for (slow in listOf(0, 1, 2, 4, 8)) for (part in PARTS.drop(1)) for (tiny in listOf(false, true)) {
            val desk = CodeWindow(Page.Session, small, tiny = tiny).apply { board = BOARD; draw(); this.slow = slow }
            val client = desk.client()
            part.way(client, CodeWayBack())
            val name = "small=$small tiny=$tiny slow=$slow ${part.name} ${desk.pressed}"
            assertNotNull(name, desk.strip)
            part.close?.invoke(client)
            repeat(12) { client.inspect() }
            assertNull("$name ${desk.pressed}", desk.strip)
        }
    }

    /** Point 3: it is brought forward with one press, and what is there already is not pressed. */
    @Test
    fun testS3WhereTheProjectRunsOpensOnceAndClosesAgain() = runTest {
        for (small in listOf(true, false)) for (page in listOf(Page.Session) + ELSEWHERE) {
            val desk = CodeWindow(page, small, large = false).apply { board = BOARD; draw() }
            val client = desk.client()
            val name = "$page small=$small ${desk.pressed}"
            assertTrue(name, openCodeConnect(client) is Outcome.Ok)
            assertTrue(name, openCodeConnect(client) is Outcome.Ok)
            assertNotNull(name, desk.screen().whereRuns)
            assertEquals("$name ${desk.pressed}", 1, desk.pressed.count { it == "runs-on" })
            // Somebody opens More there: that is not closed for it.
            desk.press("more-btn")
            assertTrue(closeCodeConnect(client) is Outcome.Ok)
            assertEquals(name, "more-btn", desk.strip)
        }
        // A project that is for no board has no such page.
        val none = CodeWindow(Page.Session)
        assertTrue(openCodeConnect(none.client()) is Outcome.Failed)
        assertTrue("${none.pressed}", none.pressed.isEmpty())
        assertFalse(offersConnect(none.screen(), comes = false))
        assertTrue(offersConnect(CodeWindow(Page.Session).apply { board = BOARD; draw() }.screen(), comes = false))
    }

    private suspend fun choose(client: RemoteClient, desk: CodeWindow, name: String) =
        chooseInCode(client, checkNotNull(desk.screen().whereRuns?.target).ref(), name)

    @Test
    fun aNameThatIsNotInTheListIsSaidAndLeavesNothingBehind() = runTest {
        val desk = CodeWindow(Page.Session).apply { board = BOARD; draw() }
        val client = desk.client()
        openCodeConnect(client)
        // An exact model is what the computer shows. Its list has only the kind.
        val refused = choose(client, desk, "Raspberry Pi 5") as Outcome.Failed
        assertEquals("Your computer has no choice with that name. Check the spelling, or choose it on your computer.", refused.message)
        assertEquals("Nothing was chosen", BOARD, desk.board)
        assertFalse("The list is closed again", desk.picking)
        assertEquals("Once", 1, desk.fake.delivered.count { it.key == "escape" })
        // The next try is not typed behind the first.
        assertTrue(choose(client, desk, "Raspberry Pi") is Outcome.Ok)
        assertEquals("Raspberry Pi", desk.board)
    }

    @Test
    fun aChoiceTakesThePlaceOfWhatStandsInTheSearchBox() = runTest {
        val desk = CodeWindow(Page.Session).apply { board = BOARD; draw() }
        val client = desk.client()
        openCodeConnect(client)
        pressInCode(client, checkNotNull(desk.screen().whereRuns?.target).ref())
        client.act(Intent.Click(desk.fake.elements.single { it.label == PICKER_SEARCH_LABEL }.ref()))
        client.act(Intent.Type("Beagle"))
        assertTrue(choose(client, desk, "Jetson") is Outcome.Ok)
        assertEquals("NVIDIA Jetson", desk.board)
    }

    @Test
    fun aListThatClosesLateIsNoFailure() = runTest {
        val desk = CodeWindow(Page.Session).apply { board = BOARD; draw() }
        val client = desk.client()
        openCodeConnect(client)
        pressInCode(client, checkNotNull(desk.screen().whereRuns?.target).ref())
        desk.slow = 5
        assertTrue(choose(client, desk, "Arduino") is Outcome.Ok)
        assertEquals("Arduino", desk.board)
        assertTrue("${desk.fake.delivered}", desk.fake.delivered.none { it.key == "escape" })
    }

    @Test
    fun testS3AnotherBoardAndItsAddress() = runTest {
        val desk = CodeWindow(Page.Session).apply { board = BOARD; draw() }
        val client = desk.client()
        openCodeConnect(client)
        val where = checkNotNull(desk.screen().whereRuns)
        assertTrue(setBoardAddress(client, checkNotNull(where.address).ref(), "pi@garden.local") is Outcome.Ok)
        assertEquals("Pi 5 · pi@garden.local", desk.board)
        assertTrue(chooseInCode(client, checkNotNull(desk.screen().whereRuns?.target).ref(), "arduino") is Outcome.Ok)
        assertEquals("Arduino", desk.board)
        // Without a board the button that opened it is gone. It closes all the same.
        assertTrue(chooseInCode(client, checkNotNull(desk.screen().whereRuns?.target).ref(), "No board: just this computer") is Outcome.Ok)
        assertNull(desk.screen().bar.runsOn)
        assertNotNull(desk.screen().whereRuns)
        assertTrue(closeCodeConnect(client) is Outcome.Ok)
        assertNull("${desk.pressed}", desk.strip)
        // A list of boards that was left open there closes too.
        desk.board = BOARD
        desk.draw()
        openCodeConnect(client)
        desk.press("device")
        assertTrue(closeCodeConnect(client) is Outcome.Ok)
        assertNull("${desk.pressed}", desk.strip)
        assertTrue(desk.fake.delivered.any { it.key == "escape" })
    }

    /** The button that closes a part opens it too. Somebody at the computer is quicker. */
    @Test
    fun closingAPartNeverOpensIt() = runTest {
        for (part in PARTS.drop(1)) {
            suspend fun closes(at: Int?): Int {
                val desk = CodeWindow(Page.Session).apply { board = BOARD; draw() }
                part.way(desk.client(), CodeWayBack())
                assertNotNull(part.name, desk.strip)
                val line = CodeWire(desk)
                line.before = { if (it == at) desk.closesPart() }
                part.close?.invoke(line.client())
                assertNull("${part.name}, closed there at request $at ${desk.pressed}", desk.strip)
                return line.count
            }
            // The last request is the press itself. What happens before it is seen.
            for (at in 0..<closes(null) - 1) closes(at)
        }
    }

    @Test
    fun moreThatComesLateWithoutABoardClosesToo() = runTest {
        for (slow in 0..6) {
            val desk = CodeWindow(Page.Session).apply { board = BOARD; draw() }
            val client = desk.client()
            openCodeConnect(client)
            desk.board = null
            desk.draw()
            desk.slow = slow
            closeCodeConnect(client)
            repeat(12) { client.inspect() }
            assertNull("slow=$slow ${desk.pressed}", desk.strip)
        }
    }

    @Test
    fun filesThatComeLateAreNotClosedAgain() = runTest {
        for (small in listOf(true, false)) for (slow in 0..8) {
            val desk = CodeWindow(Page.Session, small, listOpen = false).apply { this.slow = slow }
            val client = desk.client()
            val name = "small=$small slow=$slow"
            val shown = showCodeFiles(client)
            assertNotNull(name, (shown as? Outcome.Ok)?.value?.let(::codeScreen)?.files)
            repeat(12) { client.inspect() }
            assertNotNull("$name ${desk.pressed}", desk.screen().files)
        }
    }

    /** Point 4: the bar of a very narrow window has no button for it. It is in More, and More closes for it. */
    @Test
    fun testS4ReviewChangesIsFoundInMore() = runTest {
        for ((at, cover) in listOf(null, *COVERS.filter { it.small }.toTypedArray()).withIndex()) for (page in listOf(Page.Session) + ELSEWHERE) {
            val desk = CodeWindow(page, small = true, large = false, tiny = true).apply { cover?.open?.invoke(this); draw() }
            val phone = Phone(desk)
            assertTrue("$at $page", offersReview(desk.screen(), comes = page != Page.Session || cover != null))
            val result = phone.goes(way = ::openCodeReview)
            val name = "$at $page ${cover?.words} ${says(result)} ${desk.pressed}"
            assertNotNull(name, desk.screen().review)
            assertNull(name, desk.screen().more)
            assertEquals(name, listOf("more-btn", "more-review"), desk.pressed.takeLast(2))
            closeCodeReview(phone.client)
            assertNull(name, desk.strip)
        }
        // See changes stays on the card, and nothing is said not to be there.
        assertTrue(offersReview(CodeWindow(Page.Session, small = true, tiny = true).screen(), comes = false))
        assertFalse("Neither is there", offersReview(CodeWindow(Page.Start).screen(), comes = false))
        // More is open there already.
        val open = CodeWindow(Page.Session, tiny = true).apply { press("more-btn") }
        assertTrue(openCodeReview(open.client()) is Outcome.Ok)
        assertEquals(listOf("more-review"), open.pressed)
        // An older computer has it in neither: that is said, and More does not stay open for it.
        for (more in listOf(true, false)) {
            val older = CodeWindow(Page.Session).apply { knowsReview = false; draw(); if (more) press("more-btn") }
            assertTrue(openCodeReview(older.client()) is Outcome.Failed)
            assertEquals("more-btn".takeIf { more }, older.strip)
        }
    }

    /** Point 9: nothing is pressed there until the name is saved, and then only for the session it was written for. */
    @Test
    fun testS9ANameIsSavedInOneStep() = runTest {
        val desk = CodeWindow(Page.Session).apply { name = "Opening hours"; draw() }
        val client = desk.client()
        assertTrue(renameCodeSession(client, WINDOW_SESSION, "  Winter hours ") is Outcome.Ok)
        assertEquals("Winter hours", desk.name)
        assertEquals(listOf("rename", "name-box", null, null, null, "save-name"), desk.pressed)
        // The box is open there already.
        desk.press("rename")
        desk.fake.delivered.clear()
        assertNotNull(desk.screen().naming)
        assertTrue(renameCodeSession(client, WINDOW_SESSION, "Summer hours") is Outcome.Ok)
        assertEquals("Summer hours", desk.name)
        assertTrue("${desk.pressed}", "rename" !in desk.pressed)
        // Somebody opened another session meanwhile, or there is nothing to save.
        desk.fake.delivered.clear()
        assertTrue(renameCodeSession(client, "session-8", "Seeds") is Outcome.Failed)
        assertTrue(renameCodeSession(client, WINDOW_SESSION, " ") is Outcome.Failed)
        assertTrue("${desk.pressed}", desk.pressed.isEmpty())
        // The box comes late.
        desk.slow = 3
        assertTrue(renameCodeSession(client, WINDOW_SESSION, "Easter hours") is Outcome.Ok)
        repeat(4) { client.inspect() }
        assertEquals("Easter hours", desk.name)
    }

    @Test
    fun testA2BackFromEverywhere() = runTest {
        for (page in ELSEWHERE) for ((small, large) in WINDOWS) for (many in listOf(true, false)) for (list in listOf(null, true, false))
            for (session in listOf(WINDOW_SESSION, null)) for (words in listOf(null, "A shop")) {
                val desk = CodeWindow(page, small, session, words, list, large, many)
                val result = Phone(desk).goes()
                val name = "$page small=$small large=$large many=$many list=$list session=$session words=$words ${desk.pressed} ${says(result)}"
                assertTrue(name, desk.pressed.size <= 6)
                assertEquals(name, if (session != null && words == null) Page.Session else Page.Start, desk.page)
                assertTrue(name, result is Outcome.Ok)
                assertTrue(name, desk.boxes.isEmpty() && desk.sent.isEmpty())
            }
    }

    /** Somebody at the computer chose another project there and left its sessions, or its Git, showing. */
    @Test
    fun testG1TheOpenSessionIsNotOfTheProjectInFront() = runTest {
        for ((small, large) in WINDOWS) for (page in ELSEWHERE) {
            val desk = CodeWindow(page, small, large = large, front = "Garden", listOpen = null)
            val phone = Phone(desk)
            val result = phone.goes()
            val name = "$page small=$small large=$large ${desk.pressed} ${says(result)}"
            assertTrue(name, result is Outcome.Ok)
            assertEquals(name, Page.Sessions, desk.page)
            assertTrue(name, phone.back.astray)
            assertEquals(name, CodeLeft(WINDOW_SESSION, "Garden", null, seen = true), phone.visit.left)
            assertEquals("Your computer is showing the sessions of Garden.", codeInstead(desk.screen(), phone.visit, null, false, null)?.words)

            // G2: it is not gone again for nothing.
            desk.fake.delivered.clear()
            phone.goes()
            assertTrue(name, desk.pressed.isEmpty())
            // H: a session of that project ends it.
            desk.opened("session-8")
            assertEquals("talk", says(phone.goes(CodeAsk.Opened("session-8"))))
            assertNull(phone.visit.left)
        }
    }

    @Test
    fun testG3TheListThatTheWayOpenedIsClosedAgain() = runTest {
        val closed = CodeWindow(Page.Git, listOpen = false)
        Phone(closed).goes()
        assertEquals(false, closed.listOpen)
        assertEquals(listOf("projects", "new", "new", "projects"), closed.pressed)
        // It stood there before.
        for (list in listOf(true, null)) {
            val open = CodeWindow(Page.Git, listOpen = list)
            Phone(open).goes()
            assertTrue("$list ${open.pressed}", open.listShown)
        }
        // That it does not close is no reason to say that the conversation did not come.
        val stuck = CodeWindow(Page.Git, listOpen = false)
        val press = stuck.fake.onDeliver
        stuck.fake.onDeliver = { input ->
            press?.invoke(input)
            if (stuck.page == Page.Session) stuck.dead = setOf("projects")
        }
        assertEquals("talk", says(Phone(stuck).goes()))
    }

    @Test
    fun testH2NothingIsPressedBeforeTheComputerNamesTheSession() = runTest {
        for (small in listOf(true, false)) for (words in listOf(null, "A shop")) for (late in listOf(0, 1, 3, 5, 7, 9, 12, 30)) {
            val desk = CodeWindow(Page.Sessions, small, request = words, front = "Garden", large = false)
            val phone = Phone(desk)
            phone.visit = phone.visit.chose(CodeOpenProject("Garden"), WINDOW_SESSION)
            phone.line.before = { if (it == late) { assertTrue("${desk.pressed}", desk.pressed.isEmpty()); desk.opened("session-8") } }
            val result = phone.goes(CodeAsk.Opened("session-8"))
            val name = "small=$small words=$words late=$late ${says(result)} ${desk.pressed}"
            assertEquals(name, Page.Session, desk.page)
            assertTrue(name, desk.pressed.size <= 6)
            assertEquals(name, if (words == null) emptyMap<String, String>() else mapOf("session-8" to words), desk.boxes.toMap())
            assertEquals(name, words != null, phone.back.carried)
            assertTrue(name, desk.sent.isEmpty())
        }
        // It never does: that is said, and nothing was pressed.
        val never = CodeWindow(Page.Session)
        val result = Phone(never).goes(CodeAsk.Opened("session-8"))
        assertEquals("FAILED $NOT_BACK", says(result))
        assertTrue(never.pressed.isEmpty())
        // An older computer does not say which session it is.
        val older = CodeWindow(Page.Session).apply { fake.elements.toList().let { shown -> fake.codeSession = null; fake.elements.clear(); fake.elements += shown } }
        assertEquals("talk", says(showCodeConversation(older.client(), back = CodeWayBack(CodeAsk.Opened("session-8")))))
    }

    /** Also for the session that was open all along, with and without a project chosen for the request before. */
    @Test
    fun testH3OpenGoesOnWithARequestThatWaits() = runTest {
        // A newer computer keeps such a request in front as well.
        for (brings in listOf(true, false)) for (small in listOf(true, false)) for (session in listOf(WINDOW_SESSION, "session-8")) for (choose in listOf(true, false)) {
            val desk = CodeWindow(Page.Start, small, request = "A shop", large = false).apply { bringsOpened = brings }
            val phone = Phone(desk)
            if (choose) {
                phone.visit = phone.visit.chose(CodeOpenProject("Garden"), WINDOW_SESSION)
                assertTrue(openCodeProject(phone.client, "Garden") is Outcome.Ok)
                assertEquals(Page.Sessions, desk.page)
            }
            desk.opened(session)
            phone.visit = phone.visit.opened(session, 0)
            val result = phone.goes(checkNotNull(phone.visit.due(0)))
            val name = "brings=$brings small=$small session=$session chosen=$choose ${says(result)} ${desk.pressed}"
            assertEquals(name, "talk", says(result))
            assertEquals(name, mapOf(session to "A shop"), desk.boxes.toMap())
            assertTrue(name, desk.sent.isEmpty() && phone.back.carried)
        }
    }

    @Test
    fun testH4ARequestWithoutWordsStaysOnTheStartPage() = runTest {
        for (small in listOf(true, false)) for (board in listOf(true, false)) {
            val desk = CodeWindow(Page.Start, small, carried = Carried("", board = board))
            val start = checkNotNull(desk.screen().start)
            assertNull(start.request)
            assertEquals(CodeWaits.Project, start.waits)
            assertTrue(start.sends)
            assertEquals("For your Raspberry Pi 5 at pi@kitchen.local".takeIf { board }, start.board)
            desk.press("git-btn")

            // Coming back to Code ends on that page.
            val phone = Phone(desk)
            assertEquals("start(null)", says(phone.goes()))
            assertNull("It is the page that is needed", codeInstead(desk.screen(), phone.visit, null, false, WINDOW_SESSION))
            // So does Open on a session: its board would change otherwise.
            desk.opened("session-9")
            assertEquals("FAILED $PLACE_FIRST", says(phone.goes(CodeAsk.Opened("session-9"))))
            assertEquals(Page.Start, desk.page)
            assertTrue("${desk.boards}", desk.boards.isEmpty())
            assertNotNull(desk.carried)
        }
    }

    /** The connection goes at any point of the way: the next one goes on, and nobody finds a Start page that they did not ask for. */
    @Test
    fun testI1AWayThatWasCutIsGoneOnWith() = runTest {
        for (small in listOf(true, false)) for (dies in 1 until 16) {
            val desk = CodeWindow(Page.Git, small, large = false)
            val phone = Phone(desk)
            phone.line.dies = dies
            if (phone.goes() is Outcome.Ok) continue
            val screen = desk.screen()
            if (desk.page == Page.Start && screen.start != null) assertEquals(NOT_BACK, codeInstead(screen, phone.visit, null, false, WINDOW_SESSION)?.words)
            phone.line.dies = null
            assertEquals("small=$small gone at $dies", "talk", says(phone.goes()))
            assertNull(phone.visit.startedFor)
        }
    }

    @Test
    fun testA3AnyOneAnswerIsLost() = runTest {
        for (small in listOf(true, false)) for (loses in 0 until 16) {
            val desk = CodeWindow(Page.Git, small, large = false)
            val phone = Phone(desk)
            phone.line.loses = loses
            val result = phone.goes()
            assertEquals("small=$small lost $loses ${says(result)} ${desk.pressed}", Page.Session, desk.page)
            assertTrue("${desk.pressed}", desk.pressed.size <= 4)
        }
    }

    @Test
    fun testA3APageThatTurnsLate() = runTest {
        for (small in listOf(true, false)) for (slow in listOf(1, 2, 5, 9, 11, 12, 20)) {
            val desk = CodeWindow(Page.Git, small, large = false).apply { this.slow = slow }
            val phone = Phone(desk)
            val result = phone.goes()
            val name = "small=$small slow=$slow ${says(result)} ${desk.pressed}"
            assertTrue(name, desk.pressed.size <= 4)
            if (slow <= 9) assertEquals(name, Page.Session, desk.page)
            else {
                assertEquals(name, "FAILED $NOT_BACK", says(result))
                if (desk.page == Page.Start) assertTrue(name, phone.visit.leftBehind(desk.screen(), WINDOW_SESSION))
            }
        }
    }

    /**
     * Somebody at the computer does one or two things at any moments of the way. Nothing that waits
     * may go into a session, and a Start page that the way opened is not left behind without a word.
     */
    @Test
    fun testA3SomebodyWorksThereAtTheSameTime() = runTest {
        val acts = listOf("projects", "new", "agents", "git-btn", "fresh-btn", "garden", "shop", "carry", "carry-board", "session-9", "close", "files-btn", "file", "see", "live-full", "more-btn")
        val random = Random(7)
        repeat(4_000) { run ->
            val small = random.nextBoolean()
            val large = random.nextBoolean()
            val waits = random.nextInt(3) == 0
            val desk = CodeWindow(ELSEWHERE.random(random), small, large = large, listOpen = listOf(null, true, false).random(random), request = "A shop".takeIf { waits })
            val phone = Phone(desk)
            val works = List(random.nextInt(1, 3)) { random.nextInt(14) to acts.random(random) }.sortedBy { it.first }
            // Between two looks of the phone somebody went to the Start page and opened the list over it: nothing in the window tells it.
            if (small && works.size == 2 && works[1].first - works[0].first <= 1 && works[0].second in listOf("new", "carry", "carry-board") && works[1].second == "projects") return@repeat
            phone.line.before = { number ->
                for ((at, act) in works) if (at == number) when (act) {
                    "carry" -> desk.carry("A shop")
                    "carry-board" -> desk.carry("", board = true)
                    "session-9" -> desk.openedHere(act)
                    "close" -> if (desk.listShown && small) desk.press(act)
                    "new", "garden", "shop" -> if (desk.listShown) desk.press(act)
                    // Only on the page of a session, where its button is.
                    "files-btn", "file", "see", "live-full", "more-btn" -> if (desk.page == Page.Session) desk.press(act)
                    else -> desk.press(act)
                }
            }
            var dropped = false
            val press = desk.fake.onDeliver
            desk.fake.onDeliver = { input ->
                if (input.target == "new" && desk.page == Page.Start && desk.carried != null) dropped = true
                press?.invoke(input)
            }
            val result = phone.goes()
            val name = "run $run small=$small large=$large waits=$waits $works ${says(result)} ${desk.pressed} ${desk.turns}"
            assertFalse("$name boxes=${desk.boxes} boards=${desk.boards}", dropped)
            assertTrue(name, desk.pressed.size <= 8 && desk.declined.isEmpty())
            if (desk.page == Page.Start && desk.startBy == "phone" && desk.carried == null && desk.fake.codeSession != null)
                assertTrue(name, result is Outcome.Failed && (!desk.listShown || !small) == phone.visit.leftBehind(desk.screen(), desk.fake.codeSession))
        }
    }

    /** The phone's New project, from every page and window, with something that waits, seen or not. */
    @Test
    fun testC1NewProjectNeverDropsWhatWaits() = runTest {
        for (small in listOf(true, false)) for (page in ELSEWHERE + Page.Start) for (list in listOf(null, true, false)) for (words in listOf("A shop", "")) {
            val desk = CodeWindow(page, small, large = false, listOpen = list, carried = Carried(words, sends = page == Page.Start, board = words.isEmpty()))
            val result = showCodeStart(desk.client())
            val name = "$page small=$small list=$list ${says(result)} ${desk.pressed}"
            assertEquals(name, Page.Start, desk.page)
            assertNotNull(name, desk.screen().start)
            assertNotNull(name, desk.carried)
            assertTrue(name, desk.boards.isEmpty() && desk.boxes.isEmpty())
            if (page == Page.Start && desk.pressed.isNotEmpty()) assertEquals("Only what covers it closes", listOf("close"), desk.pressed)
        }
    }

    /** Chat brings something on the way there, and somebody opens the list over it. */
    @Test
    fun testC1NewProjectNeverDropsWorkThatComesOnTheWay() = runTest {
        for (page in ELSEWHERE + Page.Session) for (at in 0 until 8) for (words in listOf("", "A shop")) {
            val desk = CodeWindow(page, small = true, large = false, listOpen = null)
            val line = CodeWire(desk)
            var unseen = false
            line.before = { now ->
                if (now == at && desk.page != Page.Start) {
                    unseen = desk.listShown
                    desk.carry(words, board = words.isEmpty())
                }
                if (now == at + 1 && desk.carried != null && !desk.listShown) desk.press("projects")
            }
            val result = showCodeStart(line.client())
            // The list stood there before and after: nothing in the window tells it.
            if (unseen) continue
            val name = "$page at $at \"$words\" ${says(result)} ${desk.pressed}"
            assertTrue(name, desk.boards.isEmpty() && desk.boxes.isEmpty() && desk.sent.isEmpty())
            assertEquals(name, Page.Start, desk.page)
            assertTrue(name, result is Outcome.Ok)
        }
    }

    @Test
    fun testA9ThePartsFromEverywhere() = runTest {
        for ((small, large) in WINDOWS) for (page in ELSEWHERE) for (list in listOf(null, true)) {
            val desk = CodeWindow(page, small, large = large, listOpen = list)
            val result = Phone(desk).goes(way = ::openCodeMore)
            assertNotNull("$page small=$small list=$list ${says(result)} ${desk.pressed}", desk.screen().more)
            assertEquals("more-btn", desk.pressed.last())
        }
        // The open session is of another project: its parts are not opened, and it is held back.
        for (part in PARTS) {
            val phone = Phone(CodeWindow(Page.Git, front = "Garden"))
            assertTrue(phone.goes(way = part.way) is Outcome.Ok)
            assertEquals("Garden", phone.visit.left?.project)
            assertEquals(Page.Sessions, phone.desk.page)
        }
    }

    /** A request says that it changed only when it did. */
    @Test
    fun testJ3SaysWhetherTheRequestOrThePageChanged() = runTest {
        val desk = CodeWindow(Page.Start, request = "A shop").apply { asksToCreate = true }
        assertTrue(openCodeFolder(desk.client(), "/home/sam/bulbs") is Outcome.Ok)
        val asks = checkNotNull(desk.screen().start?.review)
        assertNull("The question is no problem as well", desk.screen().problem)
        desk.press("git-btn")
        val said = (desk.client().act(Intent.Click(asks.create.ref(), asks)) as Outcome.Failed).message
        assertFalse(said, "request changed" in said)
        assertEquals(PAGE_TURNED, asks.changed(desk.fake.snapshot()))
        assertEquals("The folder or request changed. Check it again before continuing.", asks.changed(CodeWindow(Page.Start, request = "Another shop").fake.snapshot()))
    }
}
