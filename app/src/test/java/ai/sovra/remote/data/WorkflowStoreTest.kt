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
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Workflows through the app's own store: which computer offers them, when it reads, and what a lost connection leaves. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkflowStoreTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val lifetime = SupervisorJob()
    private val desktop = FakeDesktop().apply { paired = true }
    private val computer = WorkflowsComputer(desktop)

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        desktop.onRead = { query -> computer.answer(query) ?: other(query) }
    }

    @After
    fun tearDown() {
        runBlocking { lifetime.cancelAndJoin() }
        Dispatchers.resetMain()
        main.close()
    }

    private var other: (JsonObject) -> JsonObject? = { null }

    private fun store(): RemoteStore {
        val prefs = MemoryPreferences()
        val storage = Storage(object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        })
        check(storage.saveDesktop(SavedDesktop(desktopAddress, "Work", 1)))
        return RemoteStore(storage, { desktop.transport() }, CoroutineScope(lifetime + Dispatchers.Main.immediate))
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
        other = { if (it.textField("kind") == "messages") chat else null }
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
    fun withTheWindowClosedAPlanIsReadAndDeclinedButNotBuilt() {
        desktop.windowClosed = true
        other = { query ->
            when (query.textField("kind")) {
                "chats" -> JsonObject(mapOf("chats" to kotlinx.serialization.json.JsonArray(emptyList()), "total" to JsonPrimitive(0), "open" to JsonPrimitive(chatId)))
                "messages" -> chat
                else -> null
            }
        }
        with { store ->
            until { store.state.value.chatUpdate.plans.isNotEmpty() }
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
