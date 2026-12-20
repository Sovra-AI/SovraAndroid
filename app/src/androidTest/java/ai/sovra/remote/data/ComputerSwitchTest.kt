package ai.sovra.remote.data

import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.desktopAddress
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ComputerSwitchTest {
    @Test
    fun oldNotificationCannotOpenTheSameItemOnAnotherComputer() {
        fun tap() = android.content.Intent()
            .putExtra("ai.sovra.remote.notice", "same-key")
            .putExtra("ai.sovra.remote.selection", "work")
        assertNull(ai.sovra.remote.notify.takeNotice(tap(), "personal"))
        assertNull(ai.sovra.remote.notify.takeNotice(tap(), null))
        val valid = tap()
        assertEquals("same-key", ai.sovra.remote.notify.takeNotice(valid, "work")?.key)
        assertNull(ai.sovra.remote.notify.takeNotice(valid, "work"))
    }

    @Test
    fun lateConnectionCannotReturnToTheOldComputer() = runBlocking(Dispatchers.Main) {
        val name = "computer-switch-${UUID.randomUUID()}"
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        try {
            val storage = Storage(context)
            val work = SavedDesktop(desktopAddress, "Work", 1)
            val home = SavedDesktop(desktopAddress.copy(device = "ee".repeat(32)), "Personal", 2)
            assertTrue(storage.saveDesktop(home))
            assertTrue(storage.saveDesktop(work))
            val started = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val desktop = FakeDesktop().apply { paired = true }
            val old = RemoteStore(storage) {
                started.complete(Unit)
                finish.await()
                desktop.transport()
            }
            old.drafts["chat:1"] = "private"
            lateinit var selected: RemoteStore
            old.replaceSession = { selected = it }
            old.startLive()
            started.await()
            assertTrue(old.selectComputer(home.address.device))
            finish.complete(Unit)
            selected.refresh()
            assertFalse(old.send("late input"))
            old.disconnectPhone()
            assertEquals(home, selected.state.value.desktop)
            assertNull(selected.state.value.snapshot)
            assertNull(selected.drafts["chat:1"])
            assertEquals(home, storage.loadDesktop())
            assertTrue(selected.selectComputer(work.address.device))
            assertEquals("private", selected.drafts["chat:1"])
            assertEquals(work, selected.state.value.desktop)
            assertNull(selected.state.value.snapshot)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
