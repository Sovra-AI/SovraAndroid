package ai.sovra.remote.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WorkspacePageTest {
    private fun page(answer: String?) = WorkspacePage().apply { evaluate = { _, reply -> reply(answer) } }

    @Test fun onlyASavedPageIsLeftWithoutAsking() = runTest {
        assertFalse(page("false").unsaved())
        assertTrue(page("true").unsaved())
        assertTrue("an unreadable answer counts as unsaved", page("null").unsaved())
        assertTrue(page(null).unsaved())
        assertTrue("no page can answer yet", WorkspacePage().unsaved())
    }

    @Test fun aSaveOnItsWayCountsAsUnsaved() = runTest {
        assertTrue(page("false").apply { waiting = true }.unsaved())
    }

    @Test fun aStuckPageIsAskedAboutAfterAShortWait() = runTest {
        var late: ((String?) -> Unit)? = null
        val page = WorkspacePage().apply { evaluate = { _, reply -> late = reply } }
        assertTrue(page.unsaved())
        assertEquals(400, currentTime)
        late?.invoke("false")
    }
}
