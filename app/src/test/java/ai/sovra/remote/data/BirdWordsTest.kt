package ai.sovra.remote.data

import ai.sovra.remote.protocol.AgentAsk
import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentCard
import ai.sovra.remote.protocol.AgentState
import ai.sovra.remote.protocol.DesktopInbox
import ai.sovra.remote.protocol.DesktopNotice
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.NoticePriority
import ai.sovra.remote.protocol.Route
import ai.sovra.remote.protocol.desktopAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BirdWordsTest {
    private val home = SavedDesktop(desktopAddress, "Home desktop", 1)
    private val connected = RemoteState(phase = Phase.Connected, desktop = home, snapshot = FakeDesktop().snapshot(), route = Route.Direct)

    private fun card(id: String, title: String = "Kitchen refit", state: AgentState = AgentState.NeedsYou, ask: AgentAsk? = AgentAsk.Question("c", emptyList())) = AgentCard(
        id = id, title = title, project = "home", branch = null, helper = "Sovra", ownCopy = false, state = state, label = "", sinceMs = 1,
        doing = "", steps = 0, plan = null, filesChanged = 0, sharedFiles = 0, lastWords = "", asks = listOfNotNull(ask),
    )

    private fun board(vararg cards: AgentCard) = AgentBoard(
        cards.toList(), cards.size.toLong(), cards.count { it.state == AgentState.NeedsYou }.toLong(), 0, emptyList(), emptyList(), loading = false,
    )

    private fun notice(key: String, agent: String? = null, title: String = "News", read: Boolean = false, question: String? = null) =
        DesktopNotice(key, "agent", NoticePriority.High, title, "", 1, read, 1, agent, question)

    private fun inbox(vararg items: DesktopNotice, unread: Long = items.count { !it.read }.toLong()) = DesktopInbox(items.toList(), unread, items.size.toLong())

    @Test
    fun theDotFollowsTheConnection() {
        assertEquals(Link.Connected, linkOf(connected))
        assertEquals("Nothing is wrong while only the window is closed", Link.Connected, linkOf(connected.copy(phase = Phase.WindowClosed)))
        assertEquals(Link.Trying, linkOf(connected.copy(phase = Phase.Connecting)))
        val waiting = ConnectionProgress(ConnectionProgress.Step.Waiting, 2, 0, 9)
        assertEquals(Link.Away, linkOf(connected.copy(phase = Phase.Unreachable, progress = waiting)))
        assertEquals(Link.Trying, linkOf(connected.copy(phase = Phase.Unreachable, progress = waiting.copy(step = ConnectionProgress.Step.Reaching))))
        for (phase in listOf(Phase.Disabled, Phase.Busy, Phase.Revoked, Phase.Incompatible, Phase.Unpaired)) assertEquals(Link.Away, linkOf(connected.copy(phase = phase)))
    }

    @Test
    fun theWordsAreTheOnesTheBarSaid() {
        assertEquals("Connected directly", connectionWords(connected))
        assertEquals("Connected through an encrypted relay", connectionWords(connected.copy(route = Route.Relay)))
        assertEquals("Nobody has to keep pressing", "Can’t reach your computer. Sovra keeps trying", connectionWords(connected.copy(phase = Phase.Unreachable)))
        assertEquals("Phone control is off", connectionWords(connected.copy(phase = Phase.Disabled)))
    }

    @Test
    fun theButtonSaysEverythingAloud() {
        assertEquals("Home desktop, connected. Opens notifications, sessions and settings", birdSays(connected, 0, 0))
        assertEquals("Home desktop, connected. 2 need you. Opens notifications, sessions and settings", birdSays(connected, 2, 2))
        assertEquals("Home desktop, connected. Working. 1 needs you. Opens notifications, sessions and settings", birdSays(connected.copy(working = true), 1, 1))
        assertEquals("Home desktop, connecting. Opens notifications, sessions and settings", birdSays(connected.copy(phase = Phase.Connecting), 0, 0))
        assertEquals("Home desktop, phone control is off. Opens your computers and settings", birdSays(connected.copy(phase = Phase.Disabled), 0, 0))
        assertEquals("Home desktop, can’t reach your computer. Sovra keeps trying. Opens notifications, sessions and settings", birdSays(connected.copy(phase = Phase.Unreachable), 0, 0))
        assertTrue(birdSays(RemoteState(), 0, 0).startsWith("Your computer, starting."))
    }

    @Test
    fun newsIsNotSaidToNeedAnybody() {
        assertEquals("Home desktop, connected. 3 new. Opens notifications, sessions and settings", birdSays(connected, 3, 0))
        assertEquals("The two add up to the number that is drawn", "Home desktop, connected. 1 needs you. 3 new. Opens notifications, sessions and settings", birdSays(connected, 4, 1))
    }

    @Test
    fun theSheetSaysInWordsThatSovraWorks() {
        assertEquals("Connected directly", sheetWords(connected, 0))
        assertEquals("Connected directly · Working…", sheetWords(connected.copy(working = true), 0))
        assertEquals("Connected through an encrypted relay · Working…", sheetWords(connected.copy(route = Route.Relay, working = true), 0))
    }

    @Test
    fun theSheetSaysWhenTheNextTryIs() {
        val lost = connected.copy(phase = Phase.Unreachable, progress = ConnectionProgress(ConnectionProgress.Step.Waiting, 2, 0, 9_000))
        assertEquals("Can’t reach your computer. Trying again in 8 s", sheetWords(lost, 1_000))
        assertEquals("Can’t reach your computer. Trying again in 1 s", sheetWords(lost, 9_500))
        assertEquals("Can’t reach your computer. Trying again shortly", sheetWords(lost.copy(progress = lost.progress?.copy(retryAt = null)), 1_000))
        assertEquals("Connecting…", sheetWords(lost.copy(progress = lost.progress?.copy(step = ConnectionProgress.Step.Reaching)), 1_000))
        assertEquals("Phone control is off", sheetWords(connected.copy(phase = Phase.Disabled), 1_000))
    }

    /** A button that comes for every quick reconnect would only move the sheet. */
    @Test
    fun aWaitCanBeCutShortOnlyWhereThereIsOne() {
        val lost = connected.copy(phase = Phase.Unreachable, progress = ConnectionProgress(ConnectionProgress.Step.Waiting, 1, 0, 9_000))
        assertTrue(offersTryNow(lost, 1))
        val trying = lost.copy(phase = Phase.Connecting, progress = ConnectionProgress(ConnectionProgress.Step.Reaching, 2, 0, null))
        assertTrue("It keeps its place during a try", offersTryNow(trying, 1))
        assertFalse(offersTryNow(trying.copy(progress = trying.progress?.copy(attempt = 1)), QUIET_MS - 1))
        assertFalse(offersTryNow(connected, 1_000))
        assertFalse("Another try alone does not help", offersTryNow(lost.copy(phase = Phase.Disabled), 1))
    }

    @Test
    fun theModelRowNamesTheModelOrSaysWhyItWaits() {
        assertEquals("Garden writer", modelNote("Garden writer", waits = false))
        assertEquals("Wait a moment. Sovra is working", modelNote("Garden writer", waits = true))
    }

    /** Said once, so the same words must be true while the phone waits and while it tries. */
    @Test
    fun aLostConnectionIsCalledOutInWordsThatHoldThroughEveryTry() {
        val lost = connected.copy(phase = Phase.Unreachable, progress = ConnectionProgress(ConnectionProgress.Step.Waiting, 2, 0, 9))
        val trying = lost.copy(phase = Phase.Connecting, progress = lost.progress?.copy(step = ConnectionProgress.Step.Reaching, attempt = 3))
        assertEquals("No connection to Home desktop. Sovra keeps trying.", lostAloud(lost))
        assertEquals(lostAloud(lost), lostAloud(trying))
        assertEquals("No connection to your computer. Sovra keeps trying.", lostAloud(RemoteState()))
    }

    @Test
    fun laterIsAboutTheEmptyChatOnly() {
        val board = board(card("a"), card("b"))
        val one = checkNotNull(forYou(listOf(notice("agent:a", "a")), board))
        val both = checkNotNull(forYou(listOf(notice("agent:a", "a"), notice("agent:b", "b")), board))
        assertEquals(both, both.unlessPutOff(PutOff().inChat("trip"), begun = false))
        val put = PutOff().adding(both, "trip")
        assertNull(both.unlessPutOff(put.inChat("trip"), begun = false))
        assertNull("One of them was answered since", one.unlessPutOff(put.inChat("trip"), begun = false))
        assertEquals("One of them is new", both, both.unlessPutOff(PutOff().adding(one, "trip").inChat("trip"), begun = false))
        assertEquals("The chat has begun: it may be said over it", both, both.unlessPutOff(put.inChat("trip"), begun = true))
        assertEquals("Another chat says it again", both, both.unlessPutOff(put.inChat("lake"), begun = false))
        assertNull("Put off one after the other", both.unlessPutOff(PutOff().adding(one, "trip").adding(both, "trip").inChat("trip"), begun = false))
    }

    /** The same session's next question comes under the key of the one before. */
    @Test
    fun laterPutsOffWhatWaitedThenAndNotWhatComesLater() {
        val first = notice("agent:a", "a")
        val put = PutOff().adding(checkNotNull(forYou(listOf(first), board(card("a")))), "trip").inChat("trip")
        for (next in listOf(first.copy(atMs = 2), first.copy(count = 2))) {
            val asks = checkNotNull(forYou(listOf(next), board(card("a"))))
            assertEquals(asks, asks.unlessPutOff(put, begun = false))
        }
        assertNull("Only its words changed", checkNotNull(forYou(listOf(first.copy(body = "Edit b.md")), board(card("a")))).unlessPutOff(put, begun = false))
    }

    @Test
    fun aSessionAndItsOwnNotificationCountOnce() {
        assertEquals(0, thingsForYou(null, null))
        assertEquals(1, thingsForYou(inbox(notice("agent:a", "a")), board(card("a"))))
        assertEquals("One session, and news about something else", 2, thingsForYou(inbox(notice("update")), board(card("a"))))
        assertEquals("It was read, and the session still waits", 1, thingsForYou(inbox(notice("agent:a", "a", read = true)), board(card("a"))))
        assertEquals("The list is only the newest part of what is unread", 40, thingsForYou(inbox(notice("agent:a", "a"), unread = 40), board(card("a"))))
        assertEquals("News of a session that works on is news, not a session that waits", 2, thingsForYou(inbox(notice("agent:b", "b")), board(card("a"), card("b", state = AgentState.Finished))))
    }

    @Test
    fun onlyWhatReallyWaitsIsSaidToNeedThePerson() {
        assertEquals(0, thingsThatWait(emptyList(), null))
        assertEquals("News alone needs nobody", 0, thingsThatWait(emptyList(), board(card("b", state = AgentState.Finished))))
        assertEquals("A session and its own notification", 1, thingsThatWait(listOf(notice("agent:a", "a")), board(card("a"))))
        assertEquals("It was read or put aside, and the session still waits", 1, thingsThatWait(emptyList(), board(card("a"))))
        assertEquals("A workflow's question, and a session", 2, thingsThatWait(listOf(notice("workflow-question:q", question = "q")), board(card("a"))))
        assertEquals("One could not finish: it does not wait on the list of sessions", 2, thingsThatWait(listOf(notice("agent:b", "b")), board(card("a"), card("b", state = AgentState.Stuck))))
    }

    @Test
    fun oneSessionIsNamedAndSaidPlainly() {
        assertNull(forYou(emptyList(), null))
        val asks = checkNotNull(forYou(listOf(notice("agent:a", "a")), board(card("a"))))
        assertEquals("Kitchen refit has a question for you.", asks.says)
        assertEquals("Kitchen refit asks", asks.short)
        assertEquals("Answer", asks.action)
        assertEquals("With when and how often it was told", setOf("agent:a 1 1"), asks.keys)
        val step = checkNotNull(forYou(listOf(notice("agent:a", "a")), board(card("a", ask = AgentAsk.Step("c", "Edit a.md", null)))))
        assertEquals("Kitchen refit needs your OK to go on.", step.says)
        assertEquals("Kitchen refit needs your OK", step.short)
    }

    @Test
    fun aNameIsNeverMadeUp() {
        val nameless = checkNotNull(forYou(listOf(notice("agent:a", "a")), board(card("a", title = " "))))
        assertEquals("One of your sessions has a question for you.", nameless.says)
        // Not on the list yet: the computer's own words for it.
        val unknown = checkNotNull(forYou(listOf(notice("agent:a", "a", title = "Shop a: needs your OK")), null))
        assertEquals("Shop a: needs your OK.", unknown.says)
        assertEquals("Open", unknown.action)
    }

    @Test
    fun severalAreCounted() {
        val sessions = checkNotNull(forYou(listOf(notice("agent:a", "a"), notice("agent:b", "b"), notice("agent:c", "c")), board(card("a"), card("b"), card("c"))))
        assertEquals("3 sessions need an answer from you.", sessions.says)
        assertEquals("See them", sessions.action)
        val mixed = checkNotNull(forYou(listOf(notice("agent:a", "a"), notice("update")), board(card("a"))))
        assertEquals("2 things need you.", mixed.says)
    }

    @Test
    fun aWorkflowsQuestionIsSaidInTheComputersWords() {
        val asks = checkNotNull(forYou(listOf(notice("workflow-question:q", title = "Your workflow \"File my invoices\" needs you", question = "q")), null))
        assertEquals("Your workflow \"File my invoices\" needs you.", asks.says)
        assertEquals("Answer", asks.action)
    }

    @Test
    fun theSessionsRowSaysWhichOneNeedsYou() {
        assertNull(sessionsNote(null))
        assertNull(sessionsNote(board(card("a", state = AgentState.Working))))
        assertEquals("Kitchen refit has a question", sessionsNote(board(card("a"))))
        assertEquals("Kitchen refit needs your OK", sessionsNote(board(card("a", ask = AgentAsk.Step("c", "Edit", null)))))
        assertEquals("2 need you", sessionsNote(board(card("a"), card("b"))))
    }

    @Test
    fun theSessionsRowDoesNotRepeatTheCardAboveIt() {
        // The computer puts it in other words, so the two are compared by session.
        val about = notice("agent:a", agent = "a", title = "Kitchen refit: has a question")
        assertNull(sessionsNote(board(card("a")), listOf(about)))
        assertEquals("Kitchen refit has a question", sessionsNote(board(card("a")), listOf(notice("agent:b", agent = "b"))))
        val several = listOf(about, notice("agent:b", agent = "b"))
        assertEquals("A card about several names none of them", "Kitchen refit has a question", sessionsNote(board(card("a")), several))
        assertEquals("2 need you", sessionsNote(board(card("a"), card("b")), listOf(about)))
    }
}
