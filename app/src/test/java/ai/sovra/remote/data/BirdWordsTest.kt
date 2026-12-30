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
        assertEquals("Home desktop, connected. Opens notifications, sessions and settings", birdSays(connected, 0))
        assertEquals("Home desktop, connected. 2 things need you. Opens notifications, sessions and settings", birdSays(connected, 2))
        assertEquals("Home desktop, connected. Working. 1 thing needs you. Opens notifications, sessions and settings", birdSays(connected.copy(working = true), 1))
        assertEquals("Home desktop, connecting. Opens notifications, sessions and settings", birdSays(connected.copy(phase = Phase.Connecting), 0))
        assertEquals("Home desktop, phone control is off. Opens your computers and settings", birdSays(connected.copy(phase = Phase.Disabled), 0))
        assertEquals("Home desktop, can’t reach your computer. Sovra keeps trying. Opens notifications, sessions and settings", birdSays(connected.copy(phase = Phase.Unreachable), 0))
        assertTrue(birdSays(RemoteState(), 0).startsWith("Your computer, starting."))
    }

    @Test
    fun theSheetSaysInWordsThatSovraWorks() {
        assertEquals("Connected directly", sheetWords(connected))
        assertEquals("Connected directly · Working…", sheetWords(connected.copy(working = true)))
        assertEquals("Connected through an encrypted relay · Working…", sheetWords(connected.copy(route = Route.Relay, working = true)))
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
        val asks = checkNotNull(forYou(listOf(notice("agent:a", "a"), notice("agent:b", "b")), board(card("a"), card("b"))))
        assertEquals(asks, asks.unlessPutOff(emptyList(), begun = false))
        assertNull(asks.unlessPutOff(listOf("agent:a", "agent:b", "update"), begun = false))
        assertEquals("One of them is new", asks, asks.unlessPutOff(listOf("agent:a"), begun = false))
        assertEquals("The chat has begun: it may be said over it", asks, asks.unlessPutOff(listOf("agent:a", "agent:b"), begun = true))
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
    fun oneSessionIsNamedAndSaidPlainly() {
        assertNull(forYou(emptyList(), null))
        val asks = checkNotNull(forYou(listOf(notice("agent:a", "a")), board(card("a"))))
        assertEquals("Kitchen refit has a question for you.", asks.says)
        assertEquals("Kitchen refit asks", asks.short)
        assertEquals("Answer", asks.action)
        assertEquals(setOf("agent:a"), asks.keys)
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
}
