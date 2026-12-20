package ai.sovra.remote.protocol

import ai.sovra.remote.data.AgentCenter
import ai.sovra.remote.ui.PendingStart
import ai.sovra.remote.ui.StartOutcome
import ai.sovra.remote.ui.ago
import ai.sovra.remote.ui.agentsSummary
import ai.sovra.remote.ui.openAgentLine
import ai.sovra.remote.ui.sentNote
import ai.sovra.remote.ui.spoken
import ai.sovra.remote.ui.startBlocker
import ai.sovra.remote.ui.startMark
import ai.sovra.remote.ui.startOutcome
import ai.sovra.remote.ui.stateLine
import ai.sovra.remote.ui.questionAnswers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun fixture(name: String) = checkNotNull(AgentsTest::class.java.getResource("/fixtures/$name")).readText().trim()
private fun compact(text: String) = Json.parseToJsonElement(text).toString()
private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

class AgentsTest {
    private val generation = "01".repeat(32)
    private val session = "03".repeat(32)
    private val board = parseAgents(json(fixture("agents-response.json")))!!

    private fun desktop() = FakeDesktop().also {
        it.onRead = { query ->
            when (query.textField("kind")) {
                "agents" -> json(fixture("agents-response.json"))
                "notifications" -> json(fixture("notifications-response.json"))
                else -> null
            }
        }
    }

    @Test
    fun requestsMatchTheDesktopFixtures() {
        assertEquals(compact(fixture("agents-request.json")), encodeRequest(RemoteOperation.Data(generation, session, 3, agentsQuery())))
        assertEquals(compact(fixture("notifications-request.json")), encodeRequest(RemoteOperation.Data(generation, session, notificationsSequence(), notificationsQuery(notificationsLimit()))))
        assertEquals(
            compact(fixture("agent-answer-request.json")),
            encodeRequest(RemoteOperation.Agent(generation, session, 4, AgentRequest.Answer("login", "npm install", true))),
        )
    }

    private fun notificationsOperation(): JsonObject = json(fixture("notifications-request.json"))["operation"]!!.jsonObject
    private fun notificationsSequence() = notificationsOperation().numberField("sequence")!!.toInt()
    private fun notificationsLimit() = notificationsOperation()["query"]!!.jsonObject.numberField("limit")!!.toInt()

    @Test
    fun writesEveryRequestAsTheDesktopReadsIt() {
        assertEquals("""{"act":"open","agent":"a"}""", AgentRequest.Open("a").toJson().toString())
        assertEquals("""{"act":"seen","agent":"a"}""", AgentRequest.Seen("a").toJson().toString())
        assertEquals("""{"act":"stop","agent":"a"}""", AgentRequest.Stop("a").toJson().toString())
        assertEquals("""{"act":"send","agent":"a","text":"Go on"}""", AgentRequest.Send("a", "Go on").toJson().toString())
        assertEquals("""{"act":"reply","agent":"a","call":"q","answers":[["Dirham"],["x","y"]]}""", AgentRequest.Reply("a", "q", listOf(listOf("Dirham"), listOf("x", "y"))).toJson().toString())
        assertEquals("""{"act":"reply","agent":"a","call":"q","answers":[]}""", AgentRequest.Reply("a", "q", emptyList()).toJson().toString())
        assertEquals("""{"act":"start","project":"/p","text":"Build","helper":"claude","own_copy":true}""", AgentRequest.Start("/p", "Build", "claude", true).toJson().toString())
        // Sovra's own helper is left out, never sent as null.
        assertEquals("""{"act":"start","project":"/p","text":"Build","own_copy":false}""", AgentRequest.Start("/p", "Build", null, false).toJson().toString())
    }

    @Test
    fun refusesWhatTheDesktopWouldRefuse() {
        assertNull(validateAgentRequest(AgentRequest.Open("a".repeat(256))))
        assertNotNull(validateAgentRequest(AgentRequest.Open("a".repeat(257))))
        assertNotNull(validateAgentRequest(AgentRequest.Stop("")))
        assertNotNull(validateAgentRequest(AgentRequest.Seen("a\nb")))
        assertNotNull(validateAgentRequest(AgentRequest.Answer("a", "", true)))
        assertNotNull(validateAgentRequest(AgentRequest.Send("a", "  ")))
        assertNotNull(validateAgentRequest(AgentRequest.Send("a", "é".repeat(32 * 1024 + 1))))
        assertNotNull(validateAgentRequest(AgentRequest.Reply("a", "q", List(17) { listOf("x") })))
        assertNotNull(validateAgentRequest(AgentRequest.Start("", "Build", null, false)))
    }

    @Test
    fun readsTheBoard() {
        assertEquals(listOf("login", "prices", "tests", "search"), board.agents.map { it.id })
        assertEquals(Triple(4L, 2L, 1L), Triple(board.total, board.needsYou, board.working))
        val login = board.agents[0]
        assertEquals("Needs you", login.label)
        assertEquals(AgentAsk.Step("npm install", "Run npm install", null), login.asks.single())
        assertTrue(login.ownCopy)
        assertNull(login.plan)
        val question = (board.agents[1].asks.single() as AgentAsk.Question).questions.single()
        assertEquals("Which currency should prices use?", question.question)
        assertEquals(listOf("Dirham", "Dollar"), question.options.map { it.label })
        assertEquals(1L to 2L, board.agents[3].plan)
        assertEquals(listOf(null, "claude", "codex"), board.helpers.map { it.id })
        assertEquals(AgentProject("/home/me/shop", "shop", false), board.projects.single())
        assertNull(parseAgents(json("""{"agents":"none"}""")))
    }

    @Test
    fun readsANumberAndModelWhenTheComputerSendsThem() {
        assertEquals(1L, board.agents[0].number)
        // An older computer sends neither; the card is the same without them.
        val bare = parseAgents(json("""{"agents":[{"id":"a","title":"Fix login","state":"working","label":"Working","since_ms":1}],"total":1,"needs_you":0,"working":1}"""))!!.agents.single()
        assertNull(bare.number)
        assertNull(bare.model)
        val row = """{"id":"a","number":3,"model":"anthropic/claude-haiku-5.5","title":"Fix login","state":"working","label":"Working","since_ms":1}"""
        val card = parseAgents(json("""{"agents":[$row],"total":1,"needs_you":0,"working":1}"""))!!.agents.single()
        assertEquals(3L, card.number)
        assertEquals("anthropic/claude-haiku-5.5", card.model)
        val unnumbered = parseAgents(json("""{"agents":[${row.replace("\"number\":3", "\"number\":0").replace("anthropic/claude-haiku-5.5", " ")}],"total":1,"needs_you":0,"working":1}"""))!!.agents.single()
        assertNull(unnumbered.number)
        assertNull(unnumbered.model)
    }

    @Test
    fun saysOneThingAboutEachAgent() {
        val one = board.agents[0].copy(doing = "All tests pass.", lastWords = "All tests pass.\nI changed two files.")
        assertEquals(one.lastWords, one.copy(state = AgentState.Finished).news)
        assertEquals("All tests pass.", one.copy(state = AgentState.Working).news)
        assertEquals("All tests pass.", one.copy(state = AgentState.Finished, lastWords = "").news)
    }

    @Test
    fun putsThoseWhoNeedThePersonFirst() {
        assertEquals(
            listOf(AgentGroup.NeedsYou to listOf("login", "prices"), AgentGroup.Working to listOf("search"), AgentGroup.Finished to listOf("tests")),
            groupAgents(board.agents).map { (group, agents) -> group to agents.map { it.id } },
        )
        assertEquals("2 need you · 1 working", agentsSummary(board))
        assertEquals("1 needs you", agentsSummary(board.copy(needsYou = 1, working = 0)))
        assertEquals("No agents yet", agentsSummary(board.copy(needsYou = 0, working = 0, total = 0)))
    }

    @Test
    fun saysWhenAStepIsShortened() {
        assertTrue(AgentAsk.Step("c", "Run a very long…", null).shortened)
        assertFalse(AgentAsk.Step("c", "Run npm install", null).shortened)
    }

    @Test
    fun answersEveryQuestionOrNone() {
        val one = AskQuestion("", "Which?", false, listOf(AskOption("A", ""), AskOption("B", "")))
        val many = one.copy(multiple = true)
        assertNull(questionAnswers(listOf(one, many), listOf(setOf("A"), emptySet()), listOf("", "")))
        assertEquals(listOf(listOf("A"), listOf("A", "B", "C")), questionAnswers(listOf(one, many), listOf(setOf("A"), setOf("B", "A")), listOf("", " C ")))
        // Typed words replace the one choice.
        assertEquals(listOf(listOf("Neither")), questionAnswers(listOf(one), listOf(setOf("A")), listOf("Neither")))
    }

    @Test
    fun saysHowLongAgo() {
        assertEquals("just now", ago(1_000, 500)) // the computer's clock may be ahead
        assertEquals("5 min", ago(0, 5 * 60_000))
        assertEquals("2 h", ago(0, 2 * 3_600_000 + 1))
        assertEquals("1 day", ago(0, 25 * 3_600_000))
        assertEquals("3 days", ago(0, 73 * 3_600_000))
    }

    @Test
    fun showsWhenAnAgentLastDidSomething() {
        val search = board.agents[3]
        assertEquals(1765340480000, search.lastActiveMs)
        val now = 1765340240000 + 10 * 60_000
        // Working and waiting: how long it has been in that state.
        assertEquals("Working · 10 min", stateLine(search, now))
        assertEquals("Needs you · 10 min", stateLine(search.copy(state = AgentState.NeedsYou, label = "Needs you"), now))
        // Otherwise: when it last did something, which survives a restart of the computer's Sovra.
        assertEquals("Finished · 6 min", stateLine(search.copy(state = AgentState.Finished, label = "Finished"), now))
        assertEquals("Earlier · 6 min", stateLine(search.copy(state = AgentState.Quiet, label = "Earlier"), now))
        // No saved time: say none, not "just now" from when the computer started.
        assertEquals("Earlier", stateLine(search.copy(state = AgentState.Quiet, label = "Earlier", lastActiveMs = null), now))
        val row = """{"id":"a","title":"t","state":"quiet","label":"Earlier","since_ms":1,"last_active_ms":null}"""
        fun read(text: String) = parseAgents(json("""{"agents":[$text],"total":1,"needs_you":0,"working":0}"""))!!.agents.single()
        assertNull(read(row).lastActiveMs)
        assertNull(read(row.replace(",\"last_active_ms\":null", "")).lastActiveMs)
        assertEquals(7L, read(row.replace("null", "7")).lastActiveMs)
    }

    @Test
    fun namesTheAgentWhoseConversationIsOpen() {
        assertEquals("Agent 3 · Search box · Sovra", openAgentLine(board, "search"))
        val unnumbered = board.copy(agents = board.agents.map { it.copy(number = null, helper = "") })
        assertEquals("Agent · Search box", openAgentLine(unnumbered, "search"))
        assertNull(openAgentLine(board, "someone else"))
        assertNull(openAgentLine(board, null))
        assertNull(openAgentLine(null, "search"))
        assertEquals("Agent 3, Search box", spoken(board.agents[3]))
    }

    @Test
    fun saysWhyStartIsUnavailable() {
        assertNull(startBlocker(connected = true, projects = 1, placed = true, words = "Add a search box"))
        assertEquals("Your computer is not connected right now. Start works again when it is.", startBlocker(false, 1, true, "Add"))
        assertEquals(
            "No project is open on your computer yet. Press “Choose a folder…” to pick where the agent should work.",
            startBlocker(true, 0, false, "Add"),
        )
        assertEquals("Choose a project above first.", startBlocker(true, 2, false, "Add"))
        assertEquals("Write what the agent should do first.", startBlocker(true, 1, true, "  "))
    }

    @Test
    fun leavesATraceOfASentMessage() {
        assertEquals("Sent: “also add tests”. It reads this when its current step ends.", sentNote(AgentState.Working, " also add tests "))
        assertEquals("Sent: “also add tests”. It reads this when its current step ends.", sentNote(AgentState.NeedsYou, "also add tests"))
        assertEquals("Sent: “carry on”.", sentNote(AgentState.Finished, "carry on"))
        val long = sentNote(AgentState.Quiet, "word ".repeat(100))
        assertTrue(long, long.length < 100 && long.endsWith("…”."))
        assertEquals("Sent: “one two”.", sentNote(AgentState.Stuck, "one\ntwo"))
    }

    @Test
    fun keepsTheWordsOfANewAgentUntilItShowsOrFails() {
        fun failed(at: Long, count: Long = 1) = DesktopNotice("agent-start", "agent", NoticePriority.High, "Add search couldn’t start", "This folder has nothing saved to copy yet.", at, false, count, null)
        fun inbox(vararg items: DesktopNotice) = DesktopInbox(items.toList(), 0, items.size.toLong())
        val before = inbox(failed(10))
        val pending = PendingStart("Add search", board.agents.map { it.id }, startMark(before), atMs = 1_000)
        // Nothing yet: the words wait.
        assertEquals(StartOutcome.Waiting, startOutcome(pending, board, before, 2_000))
        assertEquals(StartOutcome.Waiting, startOutcome(pending, null, null, 2_000))
        // The new agent is on the board: the words are no longer needed.
        val started = board.copy(agents = board.agents + board.agents[0].copy(id = "new"))
        assertEquals(StartOutcome.Started, startOutcome(pending, started, before, 2_000))
        // The computer says it could not start: its reason, with the words to put back.
        val again = failed(20, count = 2)
        assertEquals(StartOutcome.Failed(again.title, again.body), startOutcome(pending, board, inbox(again), 2_000))
        assertEquals(StartOutcome.Failed(again.title, again.body), startOutcome(pending.copy(mark = null), board, inbox(again), 2_000))
        // A failure that was there before this start is not about it.
        assertNull(startMark(inbox()))
        assertNull(startMark(null))
        // Much later, an unrelated failed start must not bring old words back.
        assertEquals(StartOutcome.Started, startOutcome(pending, board, inbox(again), 1_000 + PendingStart.KEEP_MS))
        assertEquals(pending, PendingStart.restore(pending.save()))
        assertEquals(pending.copy(mark = null), PendingStart.restore(pending.copy(mark = null).save()))
    }

    @Test
    fun answersAnAgentOnAFreshConnection() = runTest {
        val desktop = desktop()
        val asked = mutableListOf<String>()
        desktop.onAgent = { asked += it.toString(); null }
        val client = desktop.client()
        assertTrue(client.agent(AgentRequest.Answer("login", "npm install", true)) is Outcome.Ok)
        desktop.closeConnections()
        assertTrue(client.agent(AgentRequest.Stop("search")) is Outcome.Ok)
        assertEquals(listOf("hello", "agent", "hello", "agent"), desktop.requests)
        assertEquals(2, asked.size)
    }

    @Test
    fun neverRepeatsAnAnswerWhoseReplyWasLost() = runTest {
        val desktop = desktop()
        var asked = 0
        desktop.onAgent = { asked += 1; null }
        desktop.dropReplyFor = "agent"
        val result = desktop.client().agent(AgentRequest.Answer("login", "npm install", true))
        assertEquals(ErrorCode.OutcomeUnknown, (result as Outcome.Failed).code)
        assertEquals(1, asked)
    }

    @Test
    fun passesOnTheComputersOwnWordsAndReadsTheAgentsAgain() = runTest {
        val desktop = desktop()
        desktop.onAgent = { "That was already answered." }
        val center = AgentCenter { 1_000_000 }
        val result = center.act(desktop.client(), AgentRequest.Answer("login", "npm install", true))
        assertEquals("That was already answered.", (result as Outcome.Failed).message)
        assertEquals(1, desktop.requests.count { it == "agent" })
        assertEquals(4, center.state.value.board!!.agents.size)
    }

    @Test
    fun badInputCostsNoRequest() = runTest {
        val desktop = desktop()
        assertTrue(desktop.client().agent(AgentRequest.Send("login", " ")) is Outcome.Failed)
        assertEquals(emptyList<String>(), desktop.requests)
    }

    @Test
    fun asksAnOlderComputerOnceAndStaysQuiet() = runTest {
        val desktop = FakeDesktop() // answers invalid_request to both reads
        var now = 1_000_000L
        val center = AgentCenter { now }
        val client = desktop.client()
        repeat(3) { center.poll(client); now += 60_000 }
        assertTrue(center.state.value.agentsTooOld)
        assertTrue(center.state.value.inboxTooOld)
        assertNull(center.state.value.problem)
        assertEquals(2, desktop.requests.count { it.startsWith("data:") })
        // A new connection may be to an updated computer.
        center.poll(desktop.also { it.onRead = desktop().onRead }.client())
        assertFalse(center.state.value.agentsTooOld)
        assertEquals(4, center.state.value.board!!.agents.size)
    }

    @Test
    fun readsOnlyWhatIsDue() = runTest {
        val desktop = desktop()
        var now = 1_000_000L
        val center = AgentCenter { now }
        var lists = 0
        center.onInbox = { lists += 1 }
        val client = desktop.client()
        center.poll(client)
        now += AgentCenter.WATCHED_MS
        center.poll(client)
        assertEquals(2, desktop.requests.count { it.startsWith("data:") })
        center.watching = true
        center.poll(client)
        assertEquals(3, desktop.requests.count { it.startsWith("data:") })
        assertEquals(1, lists)
        // Away from the screen only the notifications are read.
        assertTrue(center.pollInbox(client) is Outcome.Ok)
        assertEquals(2, lists)
        assertEquals(4, desktop.requests.count { it.startsWith("data:") })
    }

    @Test
    fun tellsTheServiceWhenTheComputerIsGone() = runTest {
        val desktop = desktop().also { it.unreachable = true }
        val result = AgentCenter { 0 }.pollInbox(desktop.client())
        assertEquals(ErrorCode.Unreachable, (result as Outcome.Failed).code)
    }
}
