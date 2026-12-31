package ai.sovra.remote.data

import ai.sovra.remote.protocol.BoardColumn
import ai.sovra.remote.protocol.BoardComputer
import ai.sovra.remote.protocol.BoardComputer.Board
import ai.sovra.remote.protocol.BoardComputer.Task
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.PeerAddress
import ai.sovra.remote.protocol.desktopAddress
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The tasks of a computer's projects, for as long as the app runs. */
class TaskStoreTest {
    @get:Rule internal val main = StoreThread()

    private val computer = BoardComputer().apply {
        put("kitchen", Board("main", "Main board", tasks = listOf(Task(1, "Call Malik"))))
        put("garden", Board("main", "Main board"))
    }
    private val desktop = FakeDesktop().apply {
        paired = true
        onRead = computer::answer
    }
    private val work = SavedDesktop(desktopAddress, "Work", 1)
    private val home = SavedDesktop(PeerAddress("aa".repeat(32), null, listOf("127.0.0.1:2")), "Home", 2)

    private fun onMain(body: suspend () -> Unit) = runBlocking(Dispatchers.Main) { body() }

    private suspend fun TaskBook.read(): TaskBookState {
        refresh()
        return state.first { !it.reading }
    }

    @Test fun unsavedWordsStayWithTheirProjectAndTheirComputer() = onMain {
        val preferences = MemoryPreferences()
        val storage = Storage(object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = preferences
        })
        check(storage.saveDesktop(home))
        check(storage.saveDesktop(work))
        var store = RemoteStore(storage, { desktop.transport() }, main.scope)
        store.replaceSession = { next -> store = next }

        val kitchen = store.tasks("kitchen")
        assertSame("a screen that is made again finds the same one", kitchen, store.tasks("kitchen"))
        assertEquals("Call Malik", kitchen.read().boards.single().cards.single().title)
        kitchen.begin(OpeningTask.New(BoardColumn.ToDo))
        kitchen.write { it.copy(title = "Order the lamp") }
        assertNull(store.tasks("garden").state.value.task)

        assertTrue(store.selectComputer(home.address.device))
        assertNull("another computer's project of the same name", store.tasks("kitchen").state.value.task)
        assertFalse(store.tasks("kitchen").state.value.loaded)
        // The old one is closed: what still comes for it is not taken over.
        kitchen.write { it.copy(title = "Something late") }

        assertTrue(store.selectComputer(work.address.device))
        assertNotSame(kitchen, store.tasks("kitchen"))
        assertEquals("Order the lamp", store.tasks("kitchen").state.value.task!!.title)
        store.tasks("kitchen").discardTask()
        assertTrue(store.selectComputer(home.address.device))
        assertTrue(store.selectComputer(work.address.device))
        assertNull(store.tasks("kitchen").state.value.task)
        assertTrue(computer.changes.isEmpty())
    }
}
