package ai.sovra.remote.notify

import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.Preferences
import ai.sovra.remote.data.RemoteState
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.protocol.PeerAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class KeepConnectedTest {
    private fun state(phase: Phase) = RemoteState(phase = phase, desktop = SavedDesktop(PeerAddress("01".repeat(32), null, emptyList()), "Mac", 0))

    @Test
    fun isOffUntilAskedFor() = assertFalse(Preferences().keepConnected)

    @Test
    fun saysPlainlyWhatItIsDoing() {
        assertEquals("Connected to Mac", keptStatus(state(Phase.Connected), false))
        assertEquals("Update Sovra on Mac to get its notifications", keptStatus(state(Phase.Connected), true))
        assertEquals("Waiting for Mac", keptStatus(state(Phase.Unreachable), false))
        assertEquals("Phone control is off on Mac", keptStatus(state(Phase.Disabled), false))
        // Sovra's window is closed there: the notifications still arrive.
        assertEquals("Connected to Mac", keptStatus(state(Phase.WindowClosed), false))
    }

    @Test
    fun endsWhenOnlyThePersonCanHelp() {
        assertNull(keptStatus(state(Phase.Revoked), false))
        assertNull(keptStatus(state(Phase.Incompatible), false))
        assertNull(keptStatus(RemoteState(phase = Phase.Unpaired), false))
    }
}
