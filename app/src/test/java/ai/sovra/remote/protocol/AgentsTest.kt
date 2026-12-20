package ai.sovra.remote.protocol

import ai.sovra.remote.data.AgentCenter
import ai.sovra.remote.ui.ago
import ai.sovra.remote.ui.agentsSummary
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
        // An older computer sends neither; the card is the same without them.
        assertNull(board.agents[0].number)
        assertNull(board.agents[0].model)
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
