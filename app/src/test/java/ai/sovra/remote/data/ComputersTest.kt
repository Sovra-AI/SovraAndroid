package ai.sovra.remote.data

import ai.sovra.remote.protocol.PeerAddress
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ComputersTest {
    @Test
    fun migrateSwitchRefreshAndRemoveOnlyOneComputer() {
        val work = SavedDesktop(PeerAddress("01".repeat(32), null, emptyList()), "Work", 1)
        val home = SavedDesktop(PeerAddress("02".repeat(32), null, emptyList()), "Work", 2)
        val old = buildJsonObject {
            put("address", work.address.toJson())
            put("name", work.name)
            put("pairedAt", work.pairedAt)
        }
        val migrated = Computers.decode(old.toString())
        assertEquals(work, migrated.selected)
        val both = Computers.decode(migrated.select(home).encode())
        assertEquals("Work (2)", both.selected?.name)
        assertEquals(home.address, both.selected?.address)
        val moved = work.copy(address = work.address.copy(addrs = listOf("127.0.0.1:1234")))
        val switched = Computers.decode(both.select(moved).encode())
        assertEquals(moved, switched.selected)
        assertFalse(switched.selection == both.selection)
        assertEquals(switched.selection, Computers.decode(switched.select(work).encode()).selection)
        assertFalse(switched.selection == switched.select(home).select(work).selection)
        assertEquals(2, switched.all.size)
        assertFalse(switched.encode().contains("secret"))
        val remaining = Computers.decode(switched.removeSelected().encode())
        assertNull(remaining.selected)
        assertEquals(both.selected, remaining.all.single())
    }
}
