package ai.sovra.remote.notify

import ai.sovra.remote.data.Preferences
import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentState
import ai.sovra.remote.protocol.DesktopInbox
import ai.sovra.remote.protocol.DesktopNotice
import ai.sovra.remote.protocol.NoticePriority
import ai.sovra.remote.protocol.parseAgents
import ai.sovra.remote.protocol.parseNotifications
import ai.sovra.remote.ui.needsYouTitle
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NOW = 1_765_400_000_000L

private fun item(key: String = "agent:login", at: Long = NOW, title: String = "Fix the login page needs your OK", body: String = "Run npm install", read: Boolean = false, count: Long = 1, priority: NoticePriority = NoticePriority.High) =
    DesktopNotice(key, "agent", priority, title, body, at, read, count, key.removePrefix("agent:"))

private fun inbox(vararg items: DesktopNotice, total: Int = items.size) = DesktopInbox(items.toList(), items.count { !it.read }.toLong(), total.toLong())

private fun plan(inbox: DesktopInbox, told: Map<String, Told>?, seen: Boolean = false) = planNotifications(inbox, told, NOW) { seen }

class NotificationsTest {
    @Test
    fun projectRemindersReachTheBellWithoutRunningAnUnknownAction() {
        val notification = Json.parseToJsonElement("""
            {"notifications":[{"key":"todo:1","kind":"schedule","priority":"high","title":"Kitchen",
              "body":"Call Malik","at_ms":$NOW,"read":false,"action":{"label":"Open board",
              "detail":{"type":"open_project_board","project":"kitchen"}}}],"unread":1,"total":1}""")
        val list = checkNotNull(parseNotifications(notification))
        val item = list.items.single()
        assertEquals(NoticePriority.High, item.priority)
        assertEquals("Call Malik", item.body)
        assertNull(item.agent)
        val first = plan(list, emptyMap())
        assertTrue(first.post.single().alert)
        assertTrue(plan(list, first.told).post.isEmpty())
    }

    @Test
    fun readsTheDesktopFixture() {
        val text = checkNotNull(javaClass.getResource("/fixtures/notifications-response.json")).readText()
        val list = parseNotifications(Json.parseToJsonElement(text))!!
        assertEquals(listOf("update", "schedule-failed:daily"), list.items.map { it.key })
        assertEquals(1L, list.unread)
        assertEquals(NoticePriority.High, list.items[1].priority)
        assertEquals(2L, list.items[1].count)
        assertTrue(list.items.all { it.agent == null })
        assertNull(parseNotifications(Json.parseToJsonElement("[]")))
    }

    @Test
    fun knowsWhichAgentANotificationIsAbout() {
        val list = parseNotifications(Json.parseToJsonElement("""{"notifications":[{"key":"agent:login","kind":"agent","priority":"high","title":"t","body":"b","at_ms":1,"read":false,"count":1,"action":{"label":"Open","detail":{"type":"open_agent","session_id":"login"}}}],"unread":1,"total":1,"update":null}"""))!!
        assertEquals("login", list.items.single().agent)
    }

    @Test
    fun showsNewsOnceAlsoAfterARestart() {
        val first = plan(inbox(item()), emptyMap())
        assertEquals(listOf(Post(item(), alert = true)), first.post)
        val saved = decodeTold(encodeTold(first.told))
        assertEquals(first.told, saved)
        val again = plan(inbox(item()), saved)
        assertTrue(again.post.isEmpty() && again.cancel.isEmpty())
    }

    @Test
    fun theSameKeyWithNewNewsAlertsAgain() {
        val told = plan(inbox(item()), emptyMap()).told
        assertTrue(plan(inbox(item(at = NOW + 1, title = "Fix the login page finished")), told).post.single().alert)
        assertTrue(plan(inbox(item(count = 2)), told).post.single().alert)
    }

    @Test
    fun newWordsAloneChangeItQuietly() {
        val told = plan(inbox(item()), emptyMap()).told
        val changed = plan(inbox(item(body = "Run npm ci")), told)
        assertEquals(listOf(Post(item(body = "Run npm ci"), alert = false)), changed.post)
        assertTrue(plan(inbox(item(body = "Run npm ci")), changed.told).post.isEmpty())
    }

    @Test
    fun goesAwayWhenReadOrNoLongerTrue() {
        val told = plan(inbox(item()), emptyMap()).told
        val read = plan(inbox(item(read = true)), told)
        assertEquals(listOf("agent:login"), read.cancel)
        assertTrue(plan(inbox(item(read = true)), read.told).cancel.isEmpty())
        val gone = plan(inbox(), told)
        assertEquals(listOf("agent:login"), gone.cancel)
        assertTrue(gone.told.isEmpty())
    }

    @Test
    fun aCutOffListRemovesNothing() {
        val told = plan(inbox(item()), emptyMap()).told
        val cut = plan(inbox(item("agent:other"), total = 60), told)
        assertTrue(cut.cancel.isEmpty())
        assertTrue("agent:login" in cut.told)
    }

    @Test
    fun staysQuietAboutWhatIsOnScreen() {
        val seen = plan(inbox(item()), emptyMap(), seen = true)
        assertTrue(seen.post.isEmpty())
        // Leaving the screen does not bring it back.
        assertTrue(plan(inbox(item()), seen.told).post.isEmpty())
        // One already in the shade goes once it is looked at.
        assertEquals(listOf("agent:login"), plan(inbox(item()), plan(inbox(item()), emptyMap()).told, seen = true).cancel)
    }

    @Test
    fun theFirstLookDoesNotDeliverOldNews() {
        val old = NOW - 3_600_000
        val first = plan(
            inbox(item("agent:waits", at = old), item("agent:done", at = old, priority = NoticePriority.Normal), item("agent:just", priority = NoticePriority.Normal)),
            null,
        )
        assertEquals(listOf("agent:waits", "agent:just"), first.post.map { it.item.key })
        assertTrue(plan(inbox(item("agent:done", at = old, priority = NoticePriority.Normal)), first.told).post.isEmpty())
    }

    private fun waiting(inbox: DesktopInbox?, told: Map<String, Told>? = null, board: AgentBoard? = null, seen: Boolean = false) =
        waitingForYou(inbox, board, told) { seen }.map { it.key }

    @Test
    fun openingTheAppShowsWhatNeedsThePerson() {
        assertTrue(waiting(null).isEmpty())
        assertTrue(waiting(inbox()).isEmpty())
        val done = item("agent:done", priority = NoticePriority.Normal)
        assertTrue(waiting(inbox(done, item("agent:old", read = true))).isEmpty())
        assertEquals(listOf("agent:login"), waiting(inbox(done, item())))
        assertEquals(listOf("agent:b", "agent:a"), waiting(inbox(item("agent:a"), item("agent:b", at = NOW + 1), done)))
        // It is already in front of them.
        assertTrue(waiting(inbox(item()), seen = true).isEmpty())
        // Being told in the notification shade does not take it off the page.
        assertEquals(listOf("agent:login"), waiting(inbox(item()), plan(inbox(item()), emptyMap()).told))
        assertEquals("Fix the login page needs your OK", needsYouTitle(listOf(item())))
        assertEquals("3 things need you", needsYouTitle(List(3) { item("agent:$it") }))
    }

    @Test
    fun itGoesOnceTheAgentHasMovedOn() {
        val text = checkNotNull(javaClass.getResource("/fixtures/agents-response.json")).readText()
        val board = parseAgents(Json.parseToJsonElement(text))!!
        fun with(state: AgentState) = board.copy(agents = board.agents.map { if (it.id == "login") it.copy(state = state) else it })
        assertEquals(listOf("agent:login"), waiting(inbox(item()), board = with(AgentState.NeedsYou)))
        assertEquals(listOf("agent:login"), waiting(inbox(item()), board = with(AgentState.Stuck)))
        // Answered: the board knows before the list does.
        assertTrue(waiting(inbox(item()), board = with(AgentState.Working)).isEmpty())
        assertEquals(listOf("agent:gone"), waiting(inbox(item("agent:gone")), board = board))
    }

    @Test
    fun whatWasPutAsideStaysAsideUntilThereIsNews() {
        val list = inbox(item(), item("agent:other"))
        val told = decodeTold(encodeTold(dismiss(listOf(item()), list, plan(list, emptyMap()).told, NOW)))
        assertEquals(listOf("agent:other"), waiting(list, told))
        // Reading the list again keeps it aside, and does not alert.
        val again = plan(list, told)
        assertTrue(again.post.isEmpty())
        assertEquals(listOf("agent:other"), waiting(list, again.told))
        val news = inbox(item(at = NOW + 1), item("agent:other"))
        assertEquals(listOf("agent:login", "agent:other"), waiting(news, again.told))
        assertEquals(listOf("agent:login", "agent:other"), waiting(news, plan(news, again.told).told))
    }

    @Test
    fun puttingOneAsideBeforeNotificationsAreOnBringsNoBurstLater() {
        val list = inbox(item(), item("agent:done", at = NOW - 3_600_000, priority = NoticePriority.Normal))
        val told = dismiss(listOf(item()), list, null, NOW)
        assertTrue(plan(list, told).post.isEmpty())
        assertEquals(listOf("agent:new"), plan(inbox(item("agent:new")), told).post.map { it.item.key })
    }

    @Test
    fun oneSwitchNeverClaimsMoreThanWasAskedFor() {
        assertEquals(Alerts.Off, alerts(allowed = false, keepConnected = false))
        assertEquals(Alerts.Off, alerts(allowed = false, keepConnected = true))
        assertEquals(Alerts.Always, alerts(allowed = true, keepConnected = true))
        // Allowed before there was one switch: it stays as it was until they turn it on.
        assertEquals(Alerts.WhileOpen, alerts(allowed = true, keepConnected = Preferences().keepConnected))
    }

    @Test
    fun unreadableRecordsCountAsNeverLooked() {
        assertNull(decodeTold(null))
        assertNull(decodeTold("{"))
        assertNull(decodeTold("""{"a":{"at":1}}"""))
    }
}
