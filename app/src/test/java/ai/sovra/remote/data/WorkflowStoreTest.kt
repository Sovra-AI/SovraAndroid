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
import ai.sovra.remote.protocol.told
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

    /** What the app took for certain at each look, from the first look after [from] on. */
    private suspend fun quietAtEachLook(store: RemoteStore, looks: Int, from: suspend () -> Unit): List<String?> {
        from()
        return (1..looks).map { store.refresh(); store.state.value.quiet }
    }

    /**
     * **Carry on** sends a message. Sent while the helper is still building, it would build twice.
     * The computer names its open chat on every page, so without the message box nobody can say.
     */
    @Test
    fun aChatIsQuietOnlyWhereItsMessageBoxWasInSightTwice() {
        var looks = 0
        chatWithAnEmptyBox()
        desktop.element("stop", "Stop generating", "Button", 700.0)
        recordsSay { listOf("What is on the list today?") }
        desktop.onInspect = { looks += 1 }
        with { store ->
            assertEquals("it is being answered", listOf(null, null, null), quietAtEachLook(store, 3) {})
            val chat = desktop.elements.toList()
            assertEquals("another page is open there", listOf(null, null, null), quietAtEachLook(store, 3) {
                desktop.elements.clear()
                desktop.element("heading", "Projects", "Heading", 40.0)
                desktop.revision += 1
            })
            var back = 0
            val seen = mutableListOf<Int>()
            val watching = launch { store.state.collect { if (it.quiet == "chat-1" && back > 0) seen += looks - back } }
            back = looks
            desktop.elements.clear()
            desktop.elements += chat.filter { it.target != "stop" }
            desktop.revision += 1
            until { seen.isNotEmpty() }
            assertTrue("after ${seen.first()} looks", seen.first() >= 2)
            watching.cancelAndJoin()
            desktop.chatSession = "chat-2"
            desktop.revision += 1
            store.refresh()
            assertTrue("another chat starts anew", store.state.value.quiet != "chat-1")
        }
    }

    /** The helper starts on it in that moment, and a look can fall before that. */
    @Test
    fun afterAPlanIsApprovedTheLooksStartAnew() {
        alsoAnswers = { if (it.textField("kind") == "messages") chat else null }
        chatWithAnEmptyBox()
        desktop.chatSession = chatId
        with { store ->
            until { store.state.value.quiet == chatId && store.state.value.chatUpdate.plans.isNotEmpty() }
            val waiting = store.state.value.chatUpdate.plans.values.flatMap { it.plans.items }.first { it.canAnswer }
            var looks = 0
            var approved = false
            val offered = mutableListOf<Int>()
            desktop.onInspect = { if (approved) looks += 1 }
            val press = computer.onPress ?: { WorkflowsComputer.done(it) }
            computer.onPress = { approved = true; press(it) }
            val watching = launch { store.state.collect { if (approved && it.quiet != null) offered += looks } }
            store.pressWorkflow(WorkflowRequest.ApprovePlan(chatId, waiting.plan, waiting.assumptions.items.map { AssumptionAs.ItWas }))
            until { store.workflows.state.value.presses.values.singleOrNull()?.state is PressState.Done }
            until { offered.isNotEmpty() }
            assertTrue("after ${offered.first()} looks", offered.first() >= 2)
            watching.cancelAndJoin()
        }
    }

    /** Pressed at the computer it is news to the phone, and the helper may only be starting. */
    @Test
    fun aPlanThatIsSeenApprovedForTheFirstTimeStartsTheLooksAnew() {
        var messages = JsonObject(chat + ("messages" to kotlinx.serialization.json.JsonArray(emptyList())))
        alsoAnswers = { if (it.textField("kind") == "messages") messages else null }
        chatWithAnEmptyBox()
        desktop.chatSession = chatId
        with { store ->
            until { store.state.value.quiet == chatId }
            assertEquals(listOf(null, null, chatId), quietAtEachLook(store, 3) { messages = chat; desktop.revision += 1 })
            assertTrue(store.state.value.chatUpdate.plans.values.any { message -> message.plans.items.any { it.approved } })
            assertEquals("it was seen by now", listOf(chatId, chatId), quietAtEachLook(store, 2) {})
        }
    }

    /** Two parts of the app can ask in the same moment. The computer is looked at once, and that is one look. */
    @Test
    fun aLookThatTwoPartsShareCountsOnce() {
        chatWithAnEmptyBox()
        desktop.element("stop", "Stop generating", "Button", 700.0)
        recordsSay { listOf("What is on the list today?") }
        with { store ->
            store.refresh()
            assertNull(store.state.value.quiet)
            stopped()
            val looks = desktop.requests.count { it == "control:inspect" }
            // While something else is being read, both wait for their turn, and one look answers both.
            desktop.replyDelayMs = { if (it == "data") 100 else 0 }
            val skills = desktop.requests.count { it == "data:skills" }
            val other = launch { store.refreshSkillMenu(recordsOnly = true) }
            until { desktop.requests.count { it == "data:skills" } > skills }
            listOf(launch { store.refresh() }, launch { store.refresh() }).forEach { it.join() }
            other.join()
            assertEquals("they share it", looks + 1, desktop.requests.count { it == "control:inspect" })
            assertNull(store.state.value.quiet)
            store.refresh()
            assertEquals("chat-1", store.state.value.quiet)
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
            told(moved)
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
        val waits = Notice(Tone.Info, WorkflowFixtures.words(WorkflowFixtures.WAITS_FOR_THE_REPLY), stays = true)
        chatWithAnEmptyBox()
        desktop.element("stop", "Stop generating", "Button", 700.0)
        val said = java.util.concurrent.CopyOnWriteArrayList(listOf("What is on the list today?"))
        recordsSay { said }
        desktop.onSendChat = { told(waits.text) }
        with { store ->
            assertTrue(store.send("Water the plants"))
            repeat(3) { store.refresh() }
            assertEquals("it still waits", waits, store.state.value.notice)
            said += "Water the plants"
            until { store.state.value.notice == null }
            assertEquals(1, desktop.delivered.size)
        }
    }

    private val left = "Water the plants"

    /** An answer is being written in the chat, so what is sent there waits. The records are what [said] holds. */
    private fun chatThatIsAnswering(said: List<String>) {
        chatWithAnEmptyBox()
        desktop.element("stop", "Stop generating", "Button", 700.0)
        recordsSay { said }
        desktop.onSendChat = { WorkflowFixtures.sent(WorkflowFixtures.WAITS_FOR_THE_REPLY) }
    }

    private fun stopped() {
        desktop.elements.removeAll { it.target == "stop" }
        desktop.revision += 1
    }

    /** Its words went back to the computer's own message box, where the phone does not look. */
    @Test
    fun aMessageThatIsNotSentAnyMoreLeavesItsWords() {
        val said = java.util.concurrent.CopyOnWriteArrayList(listOf("What is on the list today?"))
        chatThatIsAnswering(said)
        with { store ->
            assertTrue(store.send(left))
            repeat(3) { store.refresh() }
            assertNull("it still waits", store.state.value.wordsLeft)
            // Hiding what is said about it is not giving up the words.
            store.setNotice(null)
            stopped()
            until { store.state.value.wordsLeft != null }
            assertEquals(WordsLeft("chat-1", left), store.state.value.wordsLeft)
            assertEquals("nothing is sent by itself", 1, desktop.delivered.size)
            // The offer goes while nobody can say, and comes back after two looks.
            val chat = desktop.elements.toList()
            desktop.elements.clear()
            desktop.element("heading", "Projects", "Heading", 40.0)
            desktop.revision += 1
            store.refresh()
            assertNull(store.state.value.wordsLeft)
            desktop.elements.clear()
            desktop.elements += chat
            desktop.revision += 1
            until { store.state.value.wordsLeft != null }
            // It is sent at the computer after all.
            said += left
            desktop.revision += 1
            until { store.state.value.wordsLeft == null }
        }
    }

    @Test
    fun aMessageThatDoesNotWaitAnyMoreIsNotSaidToWait() {
        chatThatIsAnswering(listOf("What is on the list today?"))
        with { store ->
            assertTrue(store.send(left))
            assertNotNull(store.state.value.notice)
            stopped()
            until { store.state.value.wordsLeft != null }
            assertNull(store.state.value.notice)
            store.endWordsLeft()
            repeat(3) { store.refresh() }
            assertNull("the person has them, or does not want them", store.state.value.wordsLeft)
        }
    }

    /** Between the end of an answer and the message in the chat there can be one look. */
    @Test
    fun oneQuietLookDoesNotSayThatAMessageWillNotCome() {
        val said = java.util.concurrent.CopyOnWriteArrayList(listOf("What is on the list today?"))
        var quiet = 0
        chatThatIsAnswering(said)
        desktop.onInspect = { if (desktop.elements.none { it.target == "stop" } && ++quiet == 2) said += left }
        with { store ->
            val seen = java.util.concurrent.CopyOnWriteArrayList<WordsLeft>()
            val watching = launch { store.state.collect { state -> state.wordsLeft?.let { seen += it } } }
            assertTrue(store.send(left))
            stopped()
            until { store.state.value.notice == null }
            repeat(3) { store.refresh() }
            watching.cancelAndJoin()
            assertEquals(emptyList<WordsLeft>(), seen)
        }
    }

    /** Another page is open on the computer, which goes on answering: its **Stop** is only out of sight. */
    @Test
    fun aChatThatIsOutOfSightIsNotTakenForQuiet() {
        val said = listOf("What is on the list today?")
        chatThatIsAnswering(said)
        with { store ->
            assertTrue(store.send(left))
            val waits = store.state.value.notice
            desktop.elements.clear()
            desktop.element("heading", "Projects", "Heading", 40.0)
            desktop.revision += 1
            repeat(4) { store.refresh() }
            assertNull("it still waits, and would be sent twice", store.state.value.wordsLeft)
            assertNotNull(waits)
            assertEquals(waits, store.state.value.notice)
            // Back on the chat, where the answer was stopped meanwhile.
            chatWithAnEmptyBox()
            desktop.revision += 1
            until { store.state.value.wordsLeft != null }
        }
    }

    /** More was said there than the phone reads, so it could stand above that. */
    @Test
    fun whereNobodyCanTellTheWordsAreNotOffered() {
        var said = listOf("What is on the list today?")
        chatWithAnEmptyBox()
        desktop.element("stop", "Stop generating", "Button", 700.0)
        var names = 0
        alsoAnswers = { query ->
            val rows = said.mapIndexed { at, text -> JsonObject(mapOf("id" to JsonPrimitive("m${names + at}"), "from" to JsonPrimitive("you"), "text" to JsonPrimitive(text))) }
            if (query.textField("kind") != "messages") null
            else JsonObject(mapOf("chat" to JsonPrimitive("chat-1"), "messages" to kotlinx.serialization.json.JsonArray(rows), "approvals" to kotlinx.serialization.json.JsonArray(emptyList())))
        }
        desktop.onSendChat = { WorkflowFixtures.sent(WorkflowFixtures.WAITS_FOR_THE_REPLY) }
        with { store ->
            assertTrue(store.send(left))
            names = 40
            said = listOf("Something else", "And more")
            stopped()
            repeat(5) { store.refresh() }
            assertNull(store.state.value.wordsLeft)
        }
    }

    @Test
    fun allThatWaitedIsKeptInItsOrderAndACommandWhole() {
        val said = java.util.concurrent.CopyOnWriteArrayList(listOf("What is on the list today?"))
        chatThatIsAnswering(said)
        with { store ->
            for (text in listOf("/workflows Water the plants", "And the roses", "And the lawn")) assertTrue(store.send(text))
            // The first one had its turn before the answer was stopped. A command stands there without its name.
            said += "Water the plants"
            repeat(2) { store.refresh() }
            stopped()
            until { store.state.value.wordsLeft != null }
            assertEquals("And the roses\n\nAnd the lawn", store.state.value.wordsLeft?.text)
        }
    }

    /** It was carried out, though it never stands in the chat. Offered again, it would be done twice. */
    @Test
    fun aCommandThatOnlyDoesSomethingThereIsNotLookedForInTheChat() {
        val looking = "Looking through what has already happened."
        chatWithAnEmptyBox()
        desktop.element("stop", "Stop generating", "Button", 700.0)
        recordsSay { listOf("What is on the list today?") }
        val messages = alsoAnswers
        fun skill(name: String, action: Boolean) = JsonObject(mapOf(
            "name" to JsonPrimitive(name), "title" to JsonPrimitive(name), "description" to JsonPrimitive(""), "argument_hint" to JsonPrimitive(""), "desktop_action" to JsonPrimitive(action),
        ))
        alsoAnswers = { query ->
            if (query.textField("kind") != "skills") messages(query)
            else JsonObject(mapOf("skills" to kotlinx.serialization.json.JsonArray(listOf(skill("find-patterns", true), skill("workflows", true), skill("table", false)))))
        }
        desktop.onSendChat = { told(looking) }
        with { store ->
            store.refreshSkillMenu(recordsOnly = true)
            until { store.state.value.skills != null }
            assertTrue("the computer listed them itself", store.state.value.skillsComplete)
            assertTrue(store.send("/find-patterns invoices"))
            stopped()
            repeat(5) { store.refresh() }
            assertNull(store.state.value.wordsLeft)
            assertEquals("what was told about it stays", looking, store.state.value.notice?.text)
            // The words after /workflows are a message like any other.
            assertTrue(store.send("/workflows File each invoice"))
            assertNull(store.state.value.wordsLeft)
        }
    }

    /** What the phone still holds may be older than the look: the workflow can be there by now. */
    @Test
    fun aChatThatCouldNotBeReadIsNotTakenForQuiet() {
        var readable = true
        alsoAnswers = { query -> if (query.textField("kind") != "messages") null else if (readable) chat else throw FakeDesktop.Refusal("busy") }
        chatWithAnEmptyBox()
        desktop.chatSession = chatId
        with { store ->
            until { store.state.value.quiet == chatId && store.state.value.chatUpdate.plans.values.any { message -> message.plans.items.any { it.approved } } }
            readable = false
            store.refresh()
            assertNull(store.state.value.quiet)
            readable = true
            store.refresh()
            assertEquals(chatId, store.state.value.quiet)
        }
    }

    /** What was said there long ago in the same words is not this message. */
    @Test
    fun aMessageInWordsThatWereSaidBeforeLeavesThemToo() {
        val said = java.util.concurrent.CopyOnWriteArrayList(listOf(left, "What is on the list today?"))
        chatThatIsAnswering(said)
        desktop.elements.replaceAll { if (it.target == "said") it.copy(messageId = "m1") else it }
        with { store ->
            assertTrue(store.send(left))
            stopped()
            until { store.state.value.wordsLeft != null }
            assertEquals(left, store.state.value.wordsLeft?.text)
        }
    }

    /** It went out, and more was said since: the last one is not the only new one. */
    @Test
    fun aMessageThatAnotherFollowedIsSeenInTheChat() {
        val said = java.util.concurrent.CopyOnWriteArrayList(listOf("What is on the list today?"))
        chatThatIsAnswering(said)
        with { store ->
            assertTrue(store.send(left))
            said += listOf(left, "And the roses")
            stopped()
            until { store.state.value.notice == null }
            repeat(4) { store.refresh() }
            assertNull(store.state.value.wordsLeft)
        }
    }

    /** It stands in the chat from the start, and still waits there. */
    @Test
    fun aMessageThatWaitsForAnAiIsSaidToWaitAlthoughItIsInTheChat() {
        val waits = Notice(Tone.Info, WorkflowFixtures.words(WorkflowFixtures.WAITS_FOR_AN_AI), stays = true)
        chatWithAnEmptyBox()
        val said = java.util.concurrent.CopyOnWriteArrayList(listOf("What is on the list today?"))
        recordsSay { said }
        desktop.onSendChat = { told(waits.text) }
        with { store ->
            assertTrue(store.send("Water the plants"))
            said += "Water the plants"
            repeat(3) { store.refresh() }
            assertEquals(waits, store.state.value.notice)
            assertNull(store.state.value.wordsLeft)
        }
    }

    /** What is said about a message stays until the next one was sent. */
    @Test
    fun whatBecameOfAMessageIsSaidUntilTheNextOneWasSent() {
        val waits = WorkflowFixtures.words(WorkflowFixtures.WAITS_FOR_THE_REPLY)
        chatWithAnEmptyBox()
        var answer: String? = waits
        desktop.onSendChat = { answer?.let(::told) }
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
