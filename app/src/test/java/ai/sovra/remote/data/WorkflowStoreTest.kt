package ai.sovra.remote.data

import ai.sovra.remote.protocol.AssumptionAs
import ai.sovra.remote.protocol.Bounds
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.WorkflowFixtures
import ai.sovra.remote.protocol.WorkflowRequest
import ai.sovra.remote.protocol.WorkflowsComputer
import ai.sovra.remote.protocol.desktopAddress
import ai.sovra.remote.protocol.textField
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Workflows through the app's own store: which computer offers them, when it reads, and what a lost connection leaves. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkflowStoreTest {
    @get:Rule internal val main = StoreThread()
    private val desktop = FakeDesktop().apply { paired = true }
    private val computer = WorkflowsComputer(desktop)

    @Before
    fun setUp() {
        desktop.onRead = { query -> computer.answer(query) ?: alsoAnswers(query) }
    }

    private val other = SavedDesktop(desktopAddress.copy(device = "ab".repeat(32)), "Personal", 2)
    private var alsoAnswers: (JsonObject) -> JsonObject? = { null }

    private fun store(): RemoteStore {
        val prefs = MemoryPreferences()
        val storage = Storage(object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        })
        check(storage.saveDesktop(other))
        check(storage.saveDesktop(SavedDesktop(desktopAddress, "Work", 1)))
        return RemoteStore(storage, { desktop.transport() }, main.scope)
    }

    private fun with(body: suspend CoroutineScope.(RemoteStore) -> Unit) = runBlocking(Dispatchers.Main) {
        val store = store()
        try {
            store.startLive()
            until { store.state.value.reachesAgents }
            body(store)
        } finally {
            store.stopLive()
        }
    }

    private suspend fun until(what: () -> Boolean) = withTimeout(5_000) { while (!what()) delay(5) }

    private val workflow = WorkflowFixtures.workflow()
    private val run = WorkflowRequest.Run(workflow.id, workflow.hash)

    @Test
    fun learnsFromHelloWhetherTheComputerOffersWorkflows() = with { store ->
        assertEquals(true, store.state.value.offersWorkflows)
    }

    @Test
    fun anOlderComputerIsAskedNothingAboutWorkflows() {
        desktop.features = null
        with { store ->
            assertEquals(false, store.state.value.offersWorkflows)
            val watching = launch { store.watchWorkflows(listOf(WorkflowPlace.All)) }
            store.pressWorkflow(WorkflowRequest.StopEverything)
            until { store.workflows.state.value.presses.values.singleOrNull()?.state is PressState.NothingDone }
            watching.cancel()
            assertTrue(computer.reads.isEmpty() && computer.presses.isEmpty())
            assertFalse(desktop.requests.any { it.startsWith("workflow") || it.startsWith("data:workflow") })
        }
    }

    @Test
    fun readsNothingAfterTheAppIsLeft() = with { store ->
        val watching = launch { store.watchWorkflows(listOf(WorkflowPlace.All)) }
        until { store.workflows.state.value.list.value != null }
        store.stopLive()
        val before = computer.reads.size
        store.workflows.lookAgain()
        delay(300)
        assertEquals(before, computer.reads.size)
        watching.cancel()
    }

    private suspend fun readsNothingMore(store: RemoteStore) {
        val before = computer.reads.size
        repeat(4) {
            store.workflows.lookAgain()
            delay(80)
        }
        assertEquals(before, computer.reads.size)
    }

    @Test
    fun aReadOnItsWayWhenThePageClosesIsTheLastOne() = with { store ->
        desktop.replyDelayMs = { op -> if (op == "data") 60 else 0 }
        val watching = launch { store.watchWorkflows(listOf(WorkflowPlace.All, WorkflowPlace.Questions)) }
        until { computer.reads.isNotEmpty() }
        watching.cancelAndJoin()
        readsNothingMore(store)
    }

    @Test
    fun theComputerThatWasLeftForAnotherIsNotReadAnyMore() = with { store ->
        store.replaceSession = {}
        val watching = launch { store.watchWorkflows(listOf(WorkflowPlace.All)) }
        until { store.workflows.state.value.list.value != null }
        assertTrue(store.selectComputer(other.address.device))
        readsNothingMore(store)
        assertNull("nothing of it is kept", store.workflows.state.value.list.value)
        watching.cancel()
    }

    /** Looking for a computer that is away is the store's own work, which waits longer each time. */
    @Test
    fun anOpenPageDoesNotLookForAComputerThatIsAway() = with { store ->
        val watching = launch { store.watchWorkflows(listOf(WorkflowPlace.All)) }
        until { store.workflows.state.value.list.value != null }
        desktop.unreachable = true
        desktop.closeConnections()
        store.refresh()
        until { store.state.value.phase == Phase.Unreachable }
        val before = desktop.tries
        repeat(20) {
            store.workflows.lookAgain()
            delay(10)
        }
        assertTrue("${desktop.tries - before} tries", desktop.tries - before <= 2)
        watching.cancel()
    }

    @Test
    fun aLostAnswerIsReadAboutAfterReconnectingAndNeverSentByItself() = with { store ->
        val place = listOf(WorkflowPlace.One(workflow.id))
        val watching = launch { store.watchWorkflows(place) }
        until { store.workflows.state.value.workflows[workflow.id]?.value != null }
        desktop.dropReplyFor = "run"
        store.pressWorkflow(run)
        // The phone connects again by itself, reads the workflow, and only then offers to try again.
        until { store.workflows.state.value.presses[run.subject]?.state == PressState.NoAnswer(lookedAgain = true) }
        delay(200)
        assertEquals(1, computer.presses.size)
        assertNotNull("what was read stays on screen", store.workflows.state.value.workflows[workflow.id]?.value)
        store.tryWorkflowAgain(run.subject)
        until { store.workflows.state.value.presses[run.subject]?.state is PressState.Done }
        assertEquals(2, computer.presses.size)
        assertEquals(computer.presses[0]["press"], computer.presses[1]["press"])
        assertEquals(computer.presses[0]["request"], computer.presses[1]["request"])
        watching.cancel()
    }

    @Test
    fun oneTapOnRunIsOnePressHoweverOftenItIsTapped() = with { store ->
        repeat(5) { store.pressWorkflow(run) }
        until { store.workflows.state.value.presses[run.subject]?.state is PressState.Done }
        assertEquals(1, computer.presses.size)
    }

    private val chat = WorkflowFixtures.answer("messages-plan-response")
    private val chatId = chat.textField("chat")!!

    @Test
    fun aPlanInTheOpenChatIsShownAndItsPressReadsTheChatAgain() {
        alsoAnswers = { if (it.textField("kind") == "messages") chat else null }
        desktop.chatSession = chatId
        val rows = WorkflowFixtures.answer("messages-plan-response").getValue("messages") as kotlinx.serialization.json.JsonArray
        rows.forEachIndexed { index, row ->
            desktop.elements += UiElement(
                "m$index", "Here is what I would build.", if ((row as JsonObject).textField("from") == "you") "Comment" else "Article", true, false, null, null, null,
                Bounds(0.0, index * 20.0, 100.0, 20.0), messageId = row.textField("id"), chatMessageIndex = index,
            )
        }
        with { store ->
            val shown = store.state.value.chatUpdate.plans.values.flatMap { it.plans.items }
            assertEquals(6, shown.size)
            assertEquals(chatId, store.state.value.chatUpdateOf)
            val waiting = shown.first { it.canAnswer }
            val asked = desktop.requests.count { it == "data:messages" }
            store.pressWorkflow(WorkflowRequest.ApprovePlan(chatId, waiting.plan, waiting.assumptions.items.map { AssumptionAs.ItWas }))
            until { store.workflows.state.value.presses.values.singleOrNull()?.state is PressState.Done }
            until { desktop.requests.count { it == "data:messages" } > asked }
        }
    }

    @Test
    fun aTaskThatWentToANewChatWasSentAndThePersonIsToldWhere() {
        val moved = "Started a new chat for this, because a workflow is planned in a chat without files."
        desktop.chatSession = "chat-new"
        desktop.onSendChat = {
            // It is said in the new chat, and nothing is left in the message box.
            val log = desktop.element("log", "Conversation", "Log", 80.0)
            desktop.replace(log, log.copy(bounds = Bounds(200.0, 80.0, 800.0, 560.0)))
            val words = desktop.element("said", "/workflows File each invoice", "Comment", 100.0)
            desktop.replace(words, words.copy(bounds = Bounds(250.0, 100.0, 600.0, 50.0), chatMessageIndex = 0))
            desktop.messageBox(holdsWords = false)
            moved
        }
        val said = JsonObject(mapOf("id" to JsonPrimitive("m1"), "from" to JsonPrimitive("you"), "text" to JsonPrimitive("/workflows File each invoice")))
        alsoAnswers = { query ->
            if (query.textField("kind") != "messages") null
            else JsonObject(mapOf("chat" to JsonPrimitive("chat-new"), "messages" to kotlinx.serialization.json.JsonArray(listOf(said)), "approvals" to kotlinx.serialization.json.JsonArray(emptyList())))
        }
        with { store ->
            assertTrue(store.send("/workflows File each invoice"))
            assertEquals(Notice(Tone.Info, moved, stays = true), store.state.value.notice)
            assertEquals(1, desktop.delivered.size)
        }
    }

    /** A chat in which something was said, and a message box that lets go of what is sent. */
    private fun chatWithAnEmptyBox() {
        desktop.chatSession = "chat-1"
        val log = desktop.element("log", "Conversation", "Log", 80.0)
        desktop.replace(log, log.copy(bounds = Bounds(200.0, 80.0, 800.0, 560.0)))
        val said = desktop.element("said", "What is on the list today?", "Comment", 100.0)
        desktop.replace(said, said.copy(bounds = Bounds(250.0, 100.0, 600.0, 50.0), chatMessageIndex = 0))
        desktop.messageBox(holdsWords = false)
    }

    /** What the person said in the chat, by its records. */
    private fun recordsSay(words: () -> List<String>) {
        alsoAnswers = { query ->
            val said = words().mapIndexed { at, text -> JsonObject(mapOf("id" to JsonPrimitive("m$at"), "from" to JsonPrimitive("you"), "text" to JsonPrimitive(text))) }
            if (query.textField("kind") != "messages") null
            else JsonObject(mapOf("chat" to JsonPrimitive("chat-1"), "messages" to kotlinx.serialization.json.JsonArray(said), "approvals" to kotlinx.serialization.json.JsonArray(emptyList())))
        }
    }

    /** "It is waiting" would be wrong from then on. */
    @Test
    fun aMessageThatNoLongerWaitsIsNotSaidToWait() {
        val waits = Notice(Tone.Info, WorkflowFixtures.notice(WorkflowFixtures.WAITS_FOR_THE_REPLY), stays = true)
        chatWithAnEmptyBox()
        desktop.element("stop", "Stop generating", "Button", 700.0)
        val said = java.util.concurrent.CopyOnWriteArrayList(listOf("What is on the list today?"))
        recordsSay { said }
        desktop.onSendChat = { waits.text }
        with { store ->
            assertTrue(store.send("Water the plants"))
            repeat(3) { store.refresh() }
            assertEquals("it still waits", waits, store.state.value.notice)
            said += "Water the plants"
            until { store.state.value.notice == null }
            assertEquals(1, desktop.delivered.size)
        }
    }

    /** It stands in the chat from the start, and still waits there. */
    @Test
    fun aMessageThatWaitsForAnAiIsSaidToWaitAlthoughItIsInTheChat() {
        val waits = Notice(Tone.Info, WorkflowFixtures.notice(WorkflowFixtures.WAITS_FOR_AN_AI), stays = true)
        chatWithAnEmptyBox()
        val said = java.util.concurrent.CopyOnWriteArrayList(listOf("What is on the list today?"))
        recordsSay { said }
        desktop.onSendChat = { waits.text }
        with { store ->
            assertTrue(store.send("Water the plants"))
            said += "Water the plants"
            repeat(3) { store.refresh() }
            assertEquals(waits, store.state.value.notice)
        }
    }

    /** What is said about a message stays until the next one was sent. */
    @Test
    fun whatBecameOfAMessageIsSaidUntilTheNextOneWasSent() {
        val waits = WorkflowFixtures.notice(WorkflowFixtures.WAITS_FOR_THE_REPLY)
        chatWithAnEmptyBox()
        var answer: String? = waits
        desktop.onSendChat = { answer }
        with { store ->
            assertTrue(store.send("Water the plants"))
            assertEquals(Notice(Tone.Info, waits, stays = true), store.state.value.notice)
            answer = null
            assertTrue(store.send("And the roses"))
            assertNull(store.state.value.notice)
            // What is said about something else is left alone.
            val other = Notice(Tone.Warning, "Something else.")
            store.setNotice(other)
            assertTrue(store.send("And the lawn"))
            assertEquals(other, store.state.value.notice)
        }
    }

    @Test
    fun withTheWindowClosedAPlanIsReadAndDeclinedButNotBuilt() {
        desktop.windowClosed = true
        var lost = 2
        alsoAnswers = { query ->
            // What is lost on the way is asked for again: the window stays closed meanwhile.
            if (query.textField("kind") in setOf("chats", "messages") && lost-- > 0) throw FakeDesktop.Refusal("busy")
            when (query.textField("kind")) {
                "chats" -> JsonObject(mapOf("chats" to kotlinx.serialization.json.JsonArray(emptyList()), "total" to JsonPrimitive(0), "open" to JsonPrimitive(chatId)))
                "messages" -> chat
                else -> null
            }
        }
        with { store ->
            // Pulling down looks now, in place of the seconds between two looks at a closed window.
            withTimeout(5_000) { while (store.state.value.chatUpdate.plans.isEmpty()) { store.pullConnection(); delay(20) } }
            assertEquals(Phase.WindowClosed, store.state.value.phase)
            val waiting = store.state.value.chatUpdate.plans.values.flatMap { it.plans.items }.first { it.canAnswer }
            val build = WorkflowRequest.ApprovePlan(chatId, waiting.plan, emptyList())
            computer.pressError = "disabled" to "Sovra's window is closed."
            store.pressWorkflow(build)
            until { (store.workflows.state.value.presses[build.subject]?.state as? PressState.NothingDone)?.windowClosed == true }
            store.pressWorkflow(WorkflowRequest.DeclinePlan(chatId, waiting.plan))
            until { store.workflows.state.value.presses[build.subject]?.state is PressState.Done }
        }
    }

    @Test
    fun aComputerThatDoesNotOfferWorkflowsIsNotSearchedForPlans() {
        desktop.windowClosed = true
        desktop.features = emptySet()
        with { store ->
            delay(200)
            assertFalse(desktop.requests.any { it == "data:messages" || it == "data:chats" })
            assertNull(store.state.value.chatUpdateOf)
        }
    }
}
