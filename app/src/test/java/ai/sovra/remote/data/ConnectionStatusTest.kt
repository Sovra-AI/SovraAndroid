package ai.sovra.remote.data

import ai.sovra.remote.protocol.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun at(step: ConnectionProgress.Step = ConnectionProgress.Step.Reaching, attempt: Int = 1, retryAt: Long? = null, since: Long = 0) =
    ConnectionProgress(step, attempt, since = since, retryAt = retryAt)

/** Same cases as the Expo app's `connection-status.test.ts`. */
class ConnectionStatusTest {
    @Test
    fun saysItIsConnectingInOneCalmSentence() {
        val starting = describeConnection(at(ConnectionProgress.Step.Starting), "Mac", 0, null)
        assertEquals(ConnectionMood.Trying, starting.mood)
        assertEquals("Connecting to Mac…", starting.title)
        assertEquals("This usually takes a few seconds.", starting.message)
        assertTrue(starting.checks.isEmpty())
        assertNull(starting.primary)
        assertEquals(listOf("Trying for 0 s"), starting.details)

        assertEquals(listOf("Trying for 3 s"), describeConnection(at(), "Mac", 3000, null).details)
    }

    @Test
    fun explainsSlowFirstTries() {
        assertTrue(describeConnection(at(), "Mac", 7000, null).message.contains("mobile data"))
        assertTrue(describeConnection(at(attempt = 2), "Mac", 0, null).message.contains("Still trying"))
    }

    @Test
    fun countsDownToTheNextTryAndOffersToTryNow() {
        val view = describeConnection(at(ConnectionProgress.Step.Waiting, attempt = 2, retryAt = 14_500), "Mac", 10_000, "Your computer took too long to answer.")
        assertEquals(ConnectionMood.Waiting, view.mood)
        assertEquals("Can’t reach Mac", view.title)
        assertEquals("Trying again in 5 s.", view.message)
        assertEquals(ConnectionAction.TryNow, view.primary)
        assertEquals(listOf("Mac is switched on and awake", "Sovra is running on it", "It is connected to the internet"), view.checks)
        assertEquals(listOf("Trying for 10 s, try 2", "Last answer: Your computer took too long to answer."), view.details)
    }

    @Test
    fun keepsTheLastFailureInTheDetailsWhileTryingAgain() {
        assertEquals(listOf("Trying for 1 s, try 2", "Last answer: offline"), describeConnection(at(attempt = 2), "Mac", 1000, "offline").details)
        // A first try has no earlier answer to show.
        assertEquals(listOf("Trying for 1 s"), describeConnection(at(), "Mac", 1000, "offline").details)
    }

    @Test
    fun listsWhatToCheckAfterRepeatedFailures() {
        assertTrue(describeConnection(at(attempt = 2), "Mac", 1000, null).checks.isEmpty())
        assertEquals(connectionChecks("Mac"), describeConnection(at(attempt = 3), "Mac", 1000, null).checks)
        // One long try gets the list too, without waiting for it to fail.
        assertTrue(describeConnection(at(), "Mac", 14_000, null).checks.isEmpty())
        assertEquals(connectionChecks("Mac"), describeConnection(at(), "Mac", 15_000, null).checks)
    }

    @Test
    fun givesEachProblemItsOwnWordsAndWayOut() {
        val off = describeProblem(Phase.Disabled, "Mac", "Phone control is off.")!!
        assertEquals("Phone control is off", off.title)
        assertTrue(off.message.contains("Use Sovra from your phone"))
        assertEquals(ConnectionAction.TryAgain, off.primary)
        assertEquals(listOf("Mac said: Phone control is off."), off.details)

        assertEquals("Mac is busy", describeProblem(Phase.Busy, "Mac", null)!!.title)
        assertEquals("Update needed", describeProblem(Phase.Incompatible, "Mac", null)!!.title)
        assertTrue(describeProblem(Phase.Busy, "Mac", null)!!.details.isEmpty())
    }

    @Test
    fun aComputerThatDoesNotKnowThisPhoneOffersToTryBeforePairingAgain() {
        val view = describeProblem(Phase.Revoked, "Mac", null)!!
        assertEquals(ConnectionMood.Attention, view.mood)
        assertEquals("Mac doesn’t recognise this phone", view.title)
        assertEquals(ConnectionAction.TryAgain, view.primary)
        assertEquals(ConnectionAction.PairAgain, view.secondary)
    }

    @Test
    fun statesThatConnectByThemselvesAreNotProblems() {
        for (phase in listOf(Phase.Loading, Phase.Unpaired, Phase.Connecting, Phase.Connected, Phase.WindowClosed, Phase.Unreachable)) {
            assertNull(phase.name, describeProblem(phase, "Mac", null))
        }
    }

    @Test
    fun aClosedWindowIsNotPhoneControlSwitchedOff() {
        // Nothing to fix and nothing to wait for: no connection page, only the one line.
        assertNull(connectionView(RemoteState(phase = Phase.WindowClosed), 0))
        assertEquals("Sovra’s window is closed on your computer. Your sessions are still running.", WINDOW_CLOSED)
        // Access switched off still gets its own page, with what to do about it.
        assertEquals("Phone control is off", connectionView(RemoteState(phase = Phase.Disabled), 0)?.title)
    }

    @Test
    fun theBannerOverContentIsOneShortLine() {
        assertEquals("Reconnecting to Mac…", connectionBanner(describeConnection(at(), "Mac", 2000, null), "Mac"))
        val waiting = describeConnection(at(ConnectionProgress.Step.Waiting, retryAt = 8000), "Mac", 3000, null)
        assertEquals("Can’t reach Mac. Trying again in 5 s.", connectionBanner(waiting, "Mac"))
        assertEquals("Phone control is off", connectionBanner(describeProblem(Phase.Disabled, "Mac", null)!!, "Mac"))
    }

    @Test
    fun buttonsSayWhatTheyDo() {
        assertEquals("Try now", actionLabel(ConnectionAction.TryNow))
        assertEquals("Try again", actionLabel(ConnectionAction.TryAgain))
        assertEquals("Pair again", actionLabel(ConnectionAction.PairAgain))
    }

    @Test
    fun aKeyThatCannotBeReadIsNotReplacedWhileAComputerIsPaired() {
        assertTrue(mayCreatePhoneKey(SecretRead.Missing, paired = false))
        assertTrue(mayCreatePhoneKey(SecretRead.Missing, paired = true))
        assertFalse(mayCreatePhoneKey(SecretRead.Unavailable, paired = true))
        // Nothing to lose before pairing: a key that will never open again can be replaced.
        assertTrue(mayCreatePhoneKey(SecretRead.Unavailable, paired = false))
        assertFalse(mayCreatePhoneKey(SecretRead.Found("abc"), paired = true))
    }

    @Test
    fun staysQuietForAQuickReconnectThenExplains() {
        assertFalse(showConnectionCard(at(), 1000))
        assertTrue(showConnectionCard(at(), 1600))
        assertTrue(showConnectionCard(at(attempt = 2), 0))
        assertTrue(showConnectionCard(at(ConnectionProgress.Step.Waiting), 0))
    }

    @Test
    fun namesThePathInPlainWords() {
        assertEquals("Connected directly", routeLabel(Route.Direct))
        assertEquals("Connected through an encrypted relay", routeLabel(Route.Relay))
        assertEquals("Connected", routeLabel(null))
    }

    @Test
    fun keepsCountingAndExplainsASlowPairing() {
        assertEquals("Pairing securely with your computer…", pairingStatus(0))
        assertEquals("Pairing securely with your computer… 2 s", pairingStatus(2400))
        assertTrue(pairingStatus(9000).contains("9 s. Over mobile data"))
    }

    @Test
    fun keepsTheTimeLevelTargetAndMessageOfATransportLogLine() {
        assertEquals(
            "14:57:55.674 D client::tls: failed to connect: No route to host",
            shortLogLine(
                "2026-11-13T14:57:55.674598Z DEBUG endpoint{id=7e7e}:relay-actor:active-relay{url=https://aps1-1.relay.n0.iroh.link./}:dialing:connect{addr=[2a01::1]:443}: iroh_relay::client::tls: failed to connect: No route to host",
            ),
        )
        assertEquals(
            "14:57:55.402 I sovra_remote_ffi: dialling the computer computer=2c28 relays=4",
            shortLogLine("2026-11-13T14:57:55.402290Z  INFO sovra_remote_ffi: dialling the computer computer=2c28 relays=4"),
        )
        assertEquals("not a log line", shortLogLine("not a log line"))
    }

    @Test
    fun theAgentsPageSaysWhyItsButtonsWait() {
        val desktop = SavedDesktop(ai.sovra.remote.protocol.PeerAddress("01".repeat(32), null, emptyList()), "Studio Mac", 7)
        var state = RemoteState(phase = Phase.Connecting, desktop = desktop)
        assertEquals(
            "Reconnecting to Studio Mac… This is how your sessions were when it last answered. The buttons work again once it is connected.",
            agentsAwayNote(state),
        )
        assertEquals("Reconnecting to Studio Mac… Your sessions will show here once it is connected.", agentsAwayNote(state, held = false))
        state = state.copy(phase = Phase.Unreachable)
        assertEquals("Can’t reach Studio Mac. Sovra keeps trying. Your sessions will show here once it is connected.", agentsAwayNote(state, held = false))
        // Between two tries it has not reached it either.
        state = state.copy(phase = Phase.Connecting, progress = at(ConnectionProgress.Step.Waiting, attempt = 2, retryAt = 5))
        assertTrue(agentsAwayNote(state)!!.startsWith("Can’t reach Studio Mac. Sovra keeps trying."))
        state = state.copy(phase = Phase.Busy, progress = null)
        assertEquals("Studio Mac is busy. Close this page to see what to do.", agentsAwayNote(state))
        assertEquals("Phone control is off. Close this page to see what to do.", agentsAwayNote(state.copy(phase = Phase.Disabled)))
        for (answering in listOf(Phase.Connected, Phase.WindowClosed)) assertNull(agentsAwayNote(state.copy(phase = answering)))
        assertEquals("Reconnecting to your computer… Your sessions will show here once it is connected.", agentsAwayNote(RemoteState(phase = Phase.Connecting), held = false))
    }

    @Test
    fun theAgentsPageStaysQuietForTheFirstMomentOfAReconnectAsTheTabsDo() {
        // Back from another app: a reconnect that takes a moment shows nothing at all.
        var state = RemoteState(phase = Phase.Connecting, progress = at(since = 1000))
        assertNull(agentsAwayNote(state, now = 1000))
        assertNull(agentsAwayNote(state, now = 2499))
        assertNull(agentsAwayNote(state, held = false, now = 2499))
        assertTrue(agentsAwayNote(state, now = 2500)!!.startsWith("Reconnecting to your computer…"))
        // Before the first try is recorded there is nothing to say yet either.
        assertNull(agentsAwayNote(state.copy(progress = null), now = 9000))
        // A try that failed, or a second one, is said at once.
        state = state.copy(progress = at(ConnectionProgress.Step.Waiting, since = 1000, retryAt = 3000))
        assertTrue(agentsAwayNote(state, now = 1000)!!.startsWith("Can’t reach your computer."))
        assertNotNull(agentsAwayNote(state.copy(progress = at(attempt = 2, since = 1000)), now = 1000))
        // A problem only the person can fix is never held back.
        assertEquals("Phone control is off. Close this page to see what to do.", agentsAwayNote(RemoteState(phase = Phase.Disabled), now = 0))
        for (answering in listOf(Phase.Connected, Phase.WindowClosed)) assertNull(agentsAwayNote(RemoteState(phase = answering), now = 0))
    }

    @Test
    fun theBellIsOfferedOnlyWhereItOpensSomething() {
        val view = ai.sovra.remote.protocol.InspectResult(emptyList(), 0, false, "dark", 100, "r1")
        val inbox = ai.sovra.remote.protocol.DesktopInbox(emptyList(), 0, 0)
        val connected = RemoteState(phase = Phase.Connected, snapshot = view)
        // Nothing read yet: nothing to open.
        assertFalse(offersBell(connected, AgentsState()))
        assertTrue(offersBell(connected, AgentsState(inbox = inbox)))
        // A computer too old for notifications answered too: its page says so.
        assertTrue(offersBell(connected, AgentsState(inboxTooOld = true)))
        // With the window closed the bell works as usual, with or without an old view.
        assertTrue(offersBell(RemoteState(phase = Phase.WindowClosed), AgentsState(inbox = inbox)))
        // Never on the connection page: the bell would open behind it.
        for (phase in listOf(Phase.Disabled, Phase.Busy, Phase.Revoked, Phase.Incompatible)) {
            assertFalse(phase.name, offersBell(connected.copy(phase = phase), AgentsState(inbox = inbox)))
        }
        assertFalse(offersBell(RemoteState(phase = Phase.Connecting), AgentsState(inbox = inbox)))
        // Reconnecting with the last view still shown keeps it.
        assertTrue(offersBell(connected.copy(phase = Phase.Connecting), AgentsState(inbox = inbox)))
    }

    @Test
    fun aClosedWindowIsLookedAtNoMoreOftenThanEveryFiveSeconds() {
        assertEquals(5000, closedLookMs(2000))
        assertEquals(5000, closedLookMs(5000))
        assertEquals(15_000, closedLookMs(15_000))
    }
}
