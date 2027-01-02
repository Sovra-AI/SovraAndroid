package ai.sovra.remote.protocol

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ports of the Expo app's `client.test.ts`. */
class ClientTest {
    private val ticket = PairingTicket(desktopAddress, SECRET)

    private fun Outcome<*>.code() = (this as? Outcome.Failed)?.code

    @Test
    fun slowRepliesOutlastTheOldEightSecondWaitWithoutReplayingInput() = runTest {
        val desktop = FakeDesktop().apply {
            onAgent = { null }
            records = emptyMap()
            replyDelayMs = { op -> when (op) {
                "control" -> 12_000L
                "data", "agent" -> 20_000L
                else -> 0L
            } }
        }
        val client = desktop.client()
        assertTrue(client.act(Intent.Key("enter")) is Outcome.Ok)
        // A desktop without records still replies with a typed refusal after the delay.
        assertEquals(ErrorCode.InvalidRequest, client.agents().code())
        assertTrue(client.agent(AgentRequest.Send("login", "Keep going")) is Outcome.Ok)
        assertEquals(listOf("hello", "control:inspect", "control:key", "data:agents", "agent"), desktop.requests)

        desktop.replyDelayMs = { if (it == "agent") 31_000L else 0L }
        assertEquals(ErrorCode.OutcomeUnknown, client.agent(AgentRequest.Stop("login")).code())
        assertTrue(client.inspect() is Outcome.Ok)
        assertEquals(listOf("agent", "hello", "control:inspect"), desktop.requests.takeLast(3))
        assertEquals(2, desktop.requests.count { it == "agent" })
    }

    @Test
    fun desktopDisconnectStopsReconnectEvenAfterListenerStops() = runTest {
        val desktop = FakeDesktop()
        val client = desktop.client()
        assertTrue(client.inspect() is Outcome.Ok)
        desktop.revokePhone()
        desktop.unreachable = true
        assertEquals(ErrorCode.NotPaired, client.inspect().code())
    }

    @Test
    fun disconnectFromSettingsWithoutAnOpenSession() = runTest {
        val desktop = FakeDesktop().apply { paired = true }
        val client = RemoteClient(desktop.transport(), desktopAddress)
        assertTrue(client.disconnectPhone())
        assertTrue(!desktop.paired)
        assertEquals(listOf("disconnect"), desktop.requests)
    }

    @Test
    fun pairsOnceThenReconnectsWithHelloWithoutANewInvitation() = runTest {
        val desktop = FakeDesktop()
        val client = RemoteClient(desktop.transport(), null)
        assertTrue(client.inspect() is Outcome.Failed)
        assertEquals(Outcome.Ok(desktopAddress), client.pair(ticket, "Pixel"))
        assertNull(desktop.invitation)
        // Re-scanning the same (now consumed) QR still succeeds via Hello.
        assertTrue(client.pair(ticket, "Pixel") is Outcome.Ok)
        val restarted = RemoteClient(desktop.transport(), desktopAddress)
        assertTrue(restarted.inspect() is Outcome.Ok)
        assertEquals(listOf("hello", "control:inspect"), desktop.requests.takeLast(2))
    }

    @Test
    fun followsTheComputerToTheAddressItReportsAtHello() = runTest {
        val moved = PeerAddress(DESKTOP, "https://relay.example/", listOf("203.0.113.10:49152"))
        val desktop = FakeDesktop().apply { paired = true; address = moved }
        val client = RemoteClient(desktop.transport(), desktopAddress)
        assertEquals(desktopAddress, client.address)
        assertTrue(client.inspect() is Outcome.Ok)
        assertEquals(moved, client.address)
        // Between relays for a moment: the saved relay stays, the direct addresses update.
        assertEquals(
            PeerAddress(DESKTOP, "https://relay.example/", emptyList()),
            followed(moved, PeerAddress(DESKTOP, null, emptyList())),
        )
        // Only the paired computer can move itself: another key is never followed.
        assertEquals(moved, followed(moved, PeerAddress("ee".repeat(32), "https://evil.example/", listOf("198.51.100.1:1"))))
        // An older computer reports nothing.
        assertEquals(moved, followed(moved, null))
    }

    @Test
    fun asksOnlyForWhatChangedSinceTheViewItHolds() = runTest {
        val desktop = FakeDesktop().apply { paired = true; namesViews = true }
        val send = desktop.element("send", "Send", "Button")
        val client = RemoteClient(desktop.transport(), desktopAddress)
        val first = client.inspect()
        assertEquals(0, desktop.unchangedReplies)
        // Nothing moved: the computer says so, and the phone keeps the view it has.
        val second = client.inspect()
        assertEquals(1, desktop.unchangedReplies)
        assertTrue(second is Outcome.Ok)
        assertEquals(first, second)
        // The window changed: the whole new view arrives.
        desktop.element("stop", "Stop", "Button")
        desktop.revision += 1
        assertEquals(2, (client.inspect() as Outcome.Ok).value.elements.size)
        assertEquals(1, desktop.unchangedReplies)
        // A press still works against a view that was confirmed, not re-sent.
        assertTrue(client.act(Intent.Click(send.ref())) is Outcome.Ok)
        assertEquals(2, desktop.unchangedReplies)
        // An older computer names no view and is asked the old way.
        val older = FakeDesktop().apply { paired = true }
        val plain = RemoteClient(older.transport(), desktopAddress)
        plain.inspect()
        assertTrue(plain.inspect() is Outcome.Ok)
        assertEquals(0, older.unchangedReplies)
    }

    @Test
    fun usesUpAFreshCodeWhenAnAlreadyPairedPhoneScansItAgain() = runTest {
        val desktop = FakeDesktop().apply { paired = true }
        assertTrue(RemoteClient(desktop.transport(), null).pair(ticket, "Pixel") is Outcome.Ok)
        assertEquals(listOf("hello", "pair"), desktop.requests)
        assertNull(desktop.invitation)
    }

    @Test
    fun staysPairedWhenTheCodeIsAlreadyUsedAfterHello() = runTest {
        val desktop = FakeDesktop().apply { paired = true; invitation = null }
        assertEquals(Outcome.Ok(desktopAddress), RemoteClient(desktop.transport(), null).pair(ticket, "Pixel"))
    }

    @Test
    fun reportsAWrongInvitationAndNeverTreatsUnreachableAsRevoked() = runTest {
        val desktop = FakeDesktop().apply { invitation = "ff".repeat(32) }
        assertEquals(ErrorCode.InvalidInvitation, RemoteClient(desktop.transport(), null).pair(ticket, "Pixel").code())
        val offline = FakeDesktop().apply { unreachable = true; paired = true }
        assertEquals(ErrorCode.Unreachable, RemoteClient(offline.transport(), desktopAddress).inspect().code())
    }

    @Test
    fun usesExactSequencesStartingAtOneAndInspectsBeforeEveryMutation() = runTest {
        val desktop = FakeDesktop()
        val send = desktop.element("send", "Send", "Button")
        val client = desktop.client()
        assertTrue(client.act(Intent.Click(send.ref())) is Outcome.Ok)
        assertTrue(client.act(Intent.Key("enter")) is Outcome.Ok)
        assertEquals(listOf(1, 2, 3, 4), desktop.sequences)
        assertEquals(listOf("hello", "control:inspect", "control:click", "control:inspect", "control:key"), desktop.requests)
        assertEquals(listOf(Input("click", "send"), Input("key", key = "enter")), desktop.delivered)
    }

    @Test
    fun retriesOnlyStaleObservationsWhichTheDesktopNeverDelivers() = runTest {
        val desktop = FakeDesktop()
        val send = desktop.element("send", "Send", "Button")
        val client = desktop.client()
        desktop.churn = 2
        assertTrue(client.act(Intent.Click(send.ref())) is Outcome.Ok)
        assertEquals(1, desktop.delivered.size)
        desktop.churn = 10
        assertEquals(ErrorCode.StaleObservation, client.act(Intent.Click(send.ref())).code())
        assertEquals(1, desktop.delivered.size)
    }

    @Test
    fun neverReplaysAMutationWhoseReplyWasLost() = runTest {
        val desktop = FakeDesktop()
        val client = desktop.client()
        assertTrue(client.inspect() is Outcome.Ok)
        val before = desktop.requests.size
        desktop.dropReplyFor = "key"
        assertEquals(ErrorCode.OutcomeUnknown, client.act(Intent.Key("enter")).code())
        assertEquals(listOf(Input("key", key = "enter")), desktop.delivered)
        assertEquals(2, desktop.requests.size - before)
        // The next mutation starts from a fresh Hello and inspection, not a replay.
        assertTrue(client.act(Intent.Key("escape")) is Outcome.Ok)
        assertEquals(listOf("enter", "escape"), desktop.delivered.map { it.key })
    }

    @Test
    fun reconnectsReadsAfterTheDesktopClosesAnIdleConnection() = runTest {
        val desktop = FakeDesktop()
        val client = desktop.client()
        assertTrue(client.inspect() is Outcome.Ok)
        desktop.closeConnections()
        assertTrue(client.inspect() is Outcome.Ok)
        assertEquals(2, desktop.requests.count { it == "hello" })
    }

    @Test
    fun refindsAControlByLabelAfterReconnectingChangesTargetIds() = runTest {
        val desktop = FakeDesktop()
        desktop.element("old", "Settings", "Button")
        val client = desktop.client()
        val settings = (client.inspect() as Outcome.Ok).value.elements[0]
        desktop.elements.clear()
        desktop.element("new", "Settings", "Button")
        assertTrue(client.act(Intent.Click(settings.ref())) is Outcome.Ok)
        assertEquals(listOf(Input("click", "new")), desktop.delivered)
        desktop.elements.clear()
        assertEquals(ErrorCode.StaleObservation, client.act(Intent.Click(settings.ref())).code())
    }

    @Test
    fun typesThroughTheRealComposerThenPressesEnter() = runTest {
        val desktop = FakeDesktop().apply { supportsAtomicSend = false }
        desktop.element("nav", "Settings", "Button")
        desktop.element("composer", "Ask Sovra anything", "MultilineTextInput", 500.0)
        val (result, _) = sendChatMessage(desktop.client(), "Hello there\nsecond line")
        assertTrue(result is Outcome.Ok)
        assertEquals(
            listOf(
                Input("click", "composer"), Input("key", key = "secondary-a"), Input("key", key = "backspace"),
                Input("type", text = "Hello there"), Input("key", key = "shift-enter"), Input("type", text = "second line"),
                Input("key", key = "enter"),
            ),
            desktop.delivered,
        )
    }

    @Test
    fun typesASkillWithWordsAfterItUnchanged() = runTest {
        val desktop = FakeDesktop().apply { supportsAtomicSend = false }
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 500.0)
        assertTrue(sendChatMessage(desktop.client(), "/table three plants").first is Outcome.Ok)
        assertTrue(Input("type", text = "/table three plants") in desktop.delivered)
    }

    @Test
    fun typesIntoAChosenFieldWithoutPressingEnter() = runTest {
        val desktop = FakeDesktop()
        val field = desktop.element("task", "Task name", "TextInput", 372.0)
        assertTrue(typeInto(desktop.client(), field, "Morning briefing") is Outcome.Ok)
        // What was typed there before goes: a second try does not stand behind the first.
        assertEquals(
            listOf(Input("click", "task"), Input("key", key = "secondary-a"), Input("key", key = "backspace"), Input("type", text = "Morning briefing")),
            desktop.delivered,
        )
    }

    @Test
    fun neverMistakesAFormFieldOrSearchBoxForTheChatBox() = runTest {
        val form = FakeDesktop().apply { supportsAtomicSend = false }
        form.element("group-name", "1. What should the group be called?", "TextInput", 336.0)
        form.element("search", "Search chats", "TextInput", 500.0)
        val (result, _) = sendChatMessage(form.client(), "hi")
        assertTrue(result is Outcome.Failed)
        assertEquals(emptyList<Input>(), form.delivered)

        val both = FakeDesktop().apply { supportsAtomicSend = false }
        both.element("search", "Search chats", "TextInput", 800.0)
        both.element("composer", "Message Sovra", "MultilineTextInput", 700.0)
        sendChatMessage(both.client(), "hi")
        assertEquals(Input("click", "composer"), both.delivered.first())
    }

    @Test
    fun stopsAfterOpeningChatIfThereIsStillNoChatBox() = runTest {
        val desktop = FakeDesktop().apply { supportsAtomicSend = false }
        desktop.element("nav-chat", "Chat", "Button", 120.0)
        val (result, partial) = sendChatMessage(desktop.client(), "hi")
        assertTrue(result is Outcome.Failed)
        assertEquals(false, partial)
        assertEquals(listOf(Input("click", "nav-chat")), desktop.delivered)
    }

    @Test
    fun priorityLockLetsUserPreemptBackgroundAndCoalescesDuplicateBackgroundKeys() = runTest {
        val lock = PriorityLock()
        val order = mutableListOf<String>()
        val holdEntered = CompletableDeferred<Unit>()
        val releaseHold = CompletableDeferred<Unit>()

        val holder = launch {
            lock.withLock(Priority.User) {
                order += "holder"
                holdEntered.complete(Unit)
                releaseHold.await()
            }
        }
        holdEntered.await()

        val bg1 = async { lock.withLock(Priority.Background, "inspect") { order += "bg-inspect-1"; "ok" } }
        yield()
        val bg2 = async { lock.withLock(Priority.Background, "inspect") { order += "bg-inspect-2"; "dup" } }
        yield()
        val user1 = async { lock.withLock(Priority.User) { order += "user-1"; "u1" } }
        yield()
        val bgAgents = async { lock.withLock(Priority.Background, "agents") { order += "bg-agents"; "a" } }
        yield()

        assertNull(bg2.await())
        releaseHold.complete(Unit)
        holder.join()
        assertEquals("ok", bg1.await())
        assertEquals("u1", user1.await())
        assertEquals("a", bgAgents.await())
        assertEquals(listOf("holder", "user-1", "bg-inspect-1", "bg-agents"), order)
    }

    /** What the plan card sends belongs to the chat with the plan. The computer turns it away while another one is open. */
    @Test
    fun aMessageMeantForOneChatNamesItAndTakesNoFilesAlong() = runTest {
        val desktop = FakeDesktop().apply { chatSession = "chat-1" }
        val requests = mutableListOf<JsonObject>()
        desktop.onSendChat = { request -> requests += request; null }
        assertTrue(sendChatMessage(desktop.client(), "Build it", inChat = "chat-1").first is Outcome.Ok)
        assertEquals("chat-1", requests.single().textField("chat"))
        assertEquals(JsonPrimitive(false), requests.single()["expect_attachments"])
        assertTrue(sendChatMessage(desktop.client(), "Hello").first is Outcome.Ok)
        assertNull("an ordinary message goes to the chat that is open", requests.last()["chat"])
    }

    private val skills = listOf(Skill("workflows", "Automate a task", "", "", aliases = listOf("workflow", "automate")), Skill("web-search", "Web search", "", "<question>"))

    @Test
    fun knowsATaskForAWorkflowFromTheListAndFromAnythingElse() {
        for (alone in listOf("/workflows", " /Workflows ", "/automate")) {
            assertTrue(alone, asksForWorkflows(alone, skills))
        }
        for (other in listOf("workflows", "/web-search workflows", "/workflowsx", "/", "", "what are /workflows", "/workflows File each invoice")) {
            assertFalse(other, asksForWorkflows(other, skills))
        }
        assertTrue("before the skills are read", asksForWorkflows("/workflows", emptyList()))
    }

    @Test
    fun knowsWhatNeverStandsInTheChat() {
        val known = skills.map { it.copy(desktopAction = it.name == "workflows") } + Skill("find-patterns", "Find patterns", "", "", aliases = listOf("patterns"), desktopAction = true)
        for (done in listOf("/find-patterns", " /Patterns invoices ")) assertFalse(done, isSaidInTheChat(done, known))
        for (said in listOf("find-patterns", "/workflows File each invoice", "/automate tidy up", "/web-search news", "/file-my-invoices", "Yes")) assertTrue(said, isSaidInTheChat(said, known))
        assertTrue("before the skills are read", isSaidInTheChat("/find-patterns", emptyList()))
    }

    /** Something is written in the open chat. */
    private fun FakeDesktop.says(text: String) {
        val log = element("log", "Conversation", "Log", 80.0)
        replace(log, log.copy(bounds = Bounds(200.0, 80.0, 800.0, 560.0)))
        val said = element("said", text, "Comment", 100.0)
        replace(said, said.copy(bounds = Bounds(250.0, 100.0, 600.0, 50.0), chatMessageIndex = 0))
    }

    /** The computer answers [example] to whatever is sent. */
    private fun answers(example: String) = FakeDesktop().apply {
        val answer = WorkflowFixtures.sent(example)
        assertEquals(JsonPrimitive(true), answer["delivered"])
        chatSession = answer.textField("chat_session")
        says("What is on the list today?")
        messageBox(holdsWords = false)
        onSendChat = { answer }
    }

    /** The person's own messages in every chat, and whether something was said before them. */
    private fun FakeDesktop.records(vararg said: String, fromTheStart: Boolean = true) {
        onRead = { query ->
            val rows = said.mapIndexed { at, text -> JsonObject(mapOf("id" to JsonPrimitive("m${at + 1}"), "from" to JsonPrimitive("you"), "text" to JsonPrimitive(text))) }
            val before = if (fromTheStart) kotlinx.serialization.json.JsonNull else JsonPrimitive(40)
            if (query.textField("kind") != "messages") null
            else JsonObject(mapOf("chat" to query["chat"]!!, "messages" to kotlinx.serialization.json.JsonArray(rows), "before" to before))
        }
    }

    /** Sent again, it would be answered twice. So it counts as sent, and the computer's words say the rest. */
    @Test
    fun aMessageThatWasTakenIsNotThePersonsToSendAgain() = runTest {
        for (example in listOf(WorkflowFixtures.WAITS_FOR_THE_REPLY, WorkflowFixtures.WAITS_FOR_AN_AI)) {
            val desktop = answers(example)
            assertEquals(example, Outcome.Ok(SaidOfMessage(WorkflowFixtures.words(example))) to false, sendChatMessage(desktop.client(), "Water the plants"))
            assertEquals(1, desktop.delivered.size)
            // Also where nobody can see its message box: the field says it, and no look at the screen.
            val elsewhere = answers(example).apply { elements.clear(); element("heading", "Projects", "Heading", 40.0) }
            val (sent, _) = sendChatMessage(elsewhere.client(), "Water the plants")
            assertEquals(example, WorkflowFixtures.words(example), ((sent as Outcome.Ok).value as SaidOfMessage).words)
        }
    }

    @Test
    fun aMessageThatSimplyWentOutHasNothingToTell() = runTest {
        val desktop = answers(WorkflowFixtures.WAITS_FOR_THE_REPLY).apply { onSendChat = null }
        assertEquals(Outcome.Ok<SaidOfMessage?>(null) to false, sendChatMessage(desktop.client(), "Water the plants"))
        assertEquals("nothing is looked for", "control:send_chat", desktop.requests.last())
    }

    /** It is named when it is still to come into the chat, so that the app sees when it no longer waits. */
    @Test
    fun aMessageThatIsStillToComeIntoTheChatIsNamed() = runTest {
        val example = WorkflowFixtures.WAITS_FOR_THE_REPLY
        suspend fun waits(text: String, vararg inTheChat: String, answering: Boolean = true, seen: InspectResult? = null): WaitingMessage? {
            val desktop = answers(example)
            if (answering) desktop.element("stop", "Stop generating", "Button", 700.0)
            desktop.records(*inTheChat)
            return ((sendChatMessage(desktop.client(), text, seen = seen).first as Outcome.Ok).value as SaidOfMessage).waits
        }
        val chat = WorkflowFixtures.sent(example).textField("chat_session")!!
        assertEquals(WaitingMessage(chat, "Water the plants", after = "m1"), waits("Water the plants", "What is on the list today?"))
        assertEquals("a command can stand there without its name", WaitingMessage(chat, "three plants", text = "/table three plants"), waits("/table three plants"))
        assertNull("it is there already", waits("Water the plants", "Water the plants"))
        assertNull("one that waits for an AI stands in the chat, now or in a moment", waits("Water the plants", answering = false))
        // The phone had seen the first of them before, so only the second can be this one.
        val seen = answers(example).apply { elements.replaceAll { if (it.target == "said") it.copy(messageId = "m1") else it } }.snapshot().copy(chatSession = chat)
        assertEquals("said long ago in the same words", WaitingMessage(chat, "Yes", after = "m1"), waits("Yes", "Yes", seen = seen))
        assertNull(waits("Yes", "Yes", "Yes", seen = seen))
        assertEquals("what was seen in another chat says nothing", null, waits("Yes", "Yes", seen = seen.copy(chatSession = "chat-9")))
    }

    /** Another page is open there, so nobody can see whether it is being answered. */
    @Test
    fun aMessageIsLookedForAlsoWhereItsChatIsOutOfSight() = runTest {
        val example = WorkflowFixtures.WAITS_FOR_THE_REPLY
        val desktop = answers(example).apply { elements.clear(); element("heading", "Projects", "Heading", 40.0); records("What is on the list today?") }
        val (sent, _) = sendChatMessage(desktop.client(), "Water the plants")
        assertEquals(WaitingMessage(desktop.chatSession!!, "Water the plants", after = "m1"), ((sent as Outcome.Ok).value as SaidOfMessage).waits)
        desktop.onRead = { throw FakeDesktop.Refusal("busy") }
        val (unread, _) = sendChatMessage(desktop.client(), "Water the plants")
        assertEquals("what it stands behind is not known", WaitingMessage(desktop.chatSession!!, "Water the plants"), ((unread as Outcome.Ok).value as SaidOfMessage).waits)
    }

    /** Said before in the same words is not this one, and a chat that went on further than is read says nothing. */
    @Test
    fun aMessageCameInOnlyAfterWhatWasSaidLast() {
        val message = WaitingMessage("chat-1", "Yes", after = "m2")
        fun came(vararg said: Pair<String, String>) = message.cameInto(NewestSaid(said.map { (id, text) -> Said(id, text) }, fromTheStart = false))
        assertEquals(false, came("m1" to "Yes", "m2" to "And now?"))
        assertEquals(true, came("m1" to "Yes", "m2" to "And now?", "m3" to "Yes"))
        assertEquals(false, came("m2" to "And now?", "m3" to "Something else"))
        assertEquals("more was said after it", true, came("m2" to "And now?", "m3" to "Yes", "m4" to "Something else"))
        assertNull(came("m8" to "Something else", "m9" to "And more"))
        assertEquals("it is there, whatever came before", true, came("m8" to "Something else", "m9" to " Yes\n"))
        val unknown = message.copy(after = null)
        assertNull("what was said last is not known", unknown.cameInto(NewestSaid(listOf(Said("m1", "And now?")), fromTheStart = false)))
        assertEquals("all of the chat was read", false, unknown.cameInto(NewestSaid(listOf(Said("m1", "And now?")), fromTheStart = true)))
    }

    /** What the message box there shows by then decides nothing any more. */
    @Test
    fun aMessageThatWasNotSentStaysThePersonsToSend() = runTest {
        for (left in listOf(true, false)) {
            val desktop = answers(WorkflowFixtures.NOT_SENT).apply { messageBox(holdsWords = left) }
            val (result, unsure) = sendChatMessage(desktop.client(), "Water the plants")
            assertEquals(WorkflowFixtures.words(WorkflowFixtures.NOT_SENT), (result as Outcome.Failed).message)
            assertTrue(unsure)
            assertEquals("it is neither looked for nor sent again", "control:send_chat", desktop.requests.last())
            assertEquals(1, desktop.delivered.size)
        }
    }

    /** The computer never says both. If it did, losing the words would be worse than keeping them. */
    @Test
    fun codeIsAnsweredByTheSameTwoFields() = runTest {
        val desktop = FakeDesktop().apply { codeSession = "code-1" }
        val client = desktop.client()
        suspend fun answer(fields: JsonObject?) = sendCodeRequest(client.also { desktop.onSendCode = { fields } }, "Fix the header", "code-1")
        assertEquals(Outcome.Ok<String?>(null) to false, answer(null))
        assertEquals(Outcome.Ok<String?>("It starts after this one.") to false, answer(told("It starts after this one.")))
        val (kept, unsure) = answer(notice("Nothing was sent."))
        assertEquals("Nothing was sent.", (kept as Outcome.Failed).message)
        assertTrue(unsure)
        assertTrue(answer(JsonObject(told("a") + notice("b"))).first is Outcome.Failed)
    }

    /** What is seen of it may be older than what the person did meanwhile. */
    @Test
    fun aLookThatBeganBeforeCountsForNothing() {
        val quiet = answers(WorkflowFixtures.WAITS_FOR_THE_REPLY).snapshot().copy(chatSession = "chat-1")
        val looks = QuietLooks()
        fun look(view: InspectResult = quiet, made: Any = Any()) = looks.after(view, looks.begin(), made)
        assertNull(look())
        assertEquals("chat-1", look())
        assertEquals("chat-1", look())
        assertNull("another chat", look(quiet.copy(chatSession = "chat-2")))
        assertNull(look())
        val begun = looks.begin()
        looks.anew()
        assertNull(looks.after(quiet, begun, Any()))
        assertNull("the first one since", look())
        assertEquals("chat-1", look())
        assertNull("another page", look(quiet.copy(elements = emptyList())))
        val shared = Any()
        assertNull(look(made = shared))
        assertNull("the same look", look(made = shared))
        assertEquals("chat-1", look())
    }

    /**
     * Pressing Send ends the look that is under way. When that was still being written the computer
     * never heard of it and counted nothing, and whether it was is chance: hence so often.
     */
    @Test
    fun aLookThatGivesWayDoesNotCostTheNextPress() = runTest {
        val desktop = FakeDesktop().apply {
            paired = true
            element("composer", "Message Sovra", "MultilineTextInput")
        }
        val client = desktop.client()
        repeat(200) { round ->
            assertTrue(client.inspect() is Outcome.Ok)
            launch(start = CoroutineStart.UNDISPATCHED) { client.inspect() }.cancelAndJoin()
            val (sent, _) = sendChatMessage(client, "Water the plants")
            assertTrue("time ${round + 1}: $sent", sent is Outcome.Ok)
        }
        assertEquals(200, desktop.delivered.size)
    }

    @Test
    fun atomicSendChatAndSendCodeCompleteInAtMostTwoRequestsAndSurfaceNotice() = runTest {
        val desktop = FakeDesktop().apply {
            chatSession = "chat-1"
            codeSession = "code-1"
        }
        val client = desktop.client()
        val beforeFirst = desktop.requests.size
        val (chatOk, chatPartial) = sendChatMessage(client, "Hello\nworld\nthree lines")
        assertTrue(chatOk is Outcome.Ok)
        assertFalse(chatPartial)
        val firstControl = desktop.requests.drop(beforeFirst).filter { it.startsWith("control:") }
        assertEquals(listOf("control:inspect", "control:send_chat"), firstControl)
        assertEquals(true, client.supportsAtomicSend)

        // Second send while held snapshot is valid takes only 1 request (after an inspect).
        assertTrue(client.inspect() is Outcome.Ok)
        val beforeSecond = desktop.requests.size
        desktop.onSendChat = { notice("I couldn't find that project. Type @ and choose a project.") }
        val (noticeResult, noticePartial) = sendChatMessage(client, "@missing add todo")
        assertEquals(ErrorCode.InvalidRequest, noticeResult.code())
        assertTrue(noticePartial)
        assertEquals("I couldn't find that project. Type @ and choose a project.", (noticeResult as Outcome.Failed).message)
        assertEquals(listOf("control:send_chat"), desktop.requests.drop(beforeSecond))

        // Code send uses atomic send_code in <= 2 requests.
        val beforeCode = desktop.requests.size
        val (codeResult, codePartial) = sendCodeRequest(client, "Run tests\nand lint", session = "code-1")
        assertTrue(codeResult is Outcome.Ok)
        assertFalse(codePartial)
        assertEquals(listOf("control:inspect", "control:send_code"), desktop.requests.drop(beforeCode))
    }

    @Test
    fun atomicSendFallsBackToLegacyFlowAndCachesUnsupportedPerGeneration() = runTest {
        val desktop = FakeDesktop().apply { supportsAtomicSend = false }
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 500.0)
        val client = desktop.client()

        val (first, firstPartial) = sendChatMessage(client, "Hello\nlegacy")
        assertTrue(first is Outcome.Ok)
        assertFalse(firstPartial)
        assertEquals(false, client.supportsAtomicSend)
        assertEquals(1, desktop.requests.count { it == "control:send_chat" })
        assertTrue(Input("click", "composer") in desktop.delivered)
        assertTrue(Input("key", key = "enter") in desktop.delivered)

        // Subsequent sends in the same generation skip send_chat completely.
        val (second, _) = sendChatMessage(client, "Second message")
        assertTrue(second is Outcome.Ok)
        assertEquals(1, desktop.requests.count { it == "control:send_chat" })

        // When the desktop updates (new generation), atomic send is tried again.
        desktop.generation = "99".repeat(32)
        desktop.supportsAtomicSend = true
        desktop.closeConnections()
        assertTrue(client.inspect() is Outcome.Ok)
        assertNull(client.supportsAtomicSend)
        val (third, _) = sendChatMessage(client, "Back on atomic")
        assertTrue(third is Outcome.Ok)
        assertEquals(true, client.supportsAtomicSend)
        assertEquals(2, desktop.requests.count { it == "control:send_chat" })
    }

    @Test
    fun missingConfirmationKeepsTheDraftWithoutSendingTwice() = runTest {
        val desktop = FakeDesktop().apply { confirmDelivery = false }
        val (result, partial) = sendChatMessage(desktop.client(), "Keep my draft")
        assertEquals(ErrorCode.OutcomeUnknown, result.code())
        assertTrue(partial)
        assertEquals(listOf("Keep my draft"), desktop.delivered.mapNotNull { it.text })
    }

    @Test
    fun refusedFirstSendDoesNotFallBackToTypingInAnotherConversation() = runTest {
        for (code in listOf(false, true)) {
            val desktop = FakeDesktop().apply {
                atomicSendError = "invalid_request"
                element("composer", "Message Sovra", "MultilineTextInput", 500.0)
            }
            val client = desktop.client()
            val (result, partial) = if (code) sendCodeRequest(client, "Review", "original")
                else sendChatMessage(client, "Hello")
            assertEquals(ErrorCode.InvalidRequest, result.code())
            assertFalse(partial)
            assertNull(client.supportsAtomicSend)
            assertTrue(desktop.delivered.isEmpty())
            assertEquals(1, desktop.requests.count { it == "control:inspect" })
        }
    }

    @Test
    fun atomicPageShortcutWillNotSendAnUnexpectedFileAfterAStaleView() = runTest {
        val desktop = FakeDesktop().apply { chatSession = "home" }
        val client = desktop.client()
        assertTrue(client.inspect() is Outcome.Ok)
        val remove = desktop.element("remove", "Remove file", "Button")
        desktop.replace(remove, remove.copy(composerAction = "remove"))
        desktop.churn = 1
        val (result, partial) = sendChatMessage(client, "/groups")
        assertEquals(ErrorCode.InvalidRequest, result.code())
        assertFalse(partial)
        assertTrue(desktop.delivered.isEmpty())
        assertEquals(1, desktop.requests.count { it == "control:send_chat" })
    }

    @Test
    fun cancellationDoesNotStrandTheNextUserInThePriorityQueue() = runTest {
        val lock = PriorityLock()
        val active = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = launch {
            lock.withLockJoining {
                active.complete(Unit)
                release.await()
            }
        }
        active.await()
        val cancelled = launch { lock.withLockJoining { error("Cancelled waiter ran") } }
        val next = async { lock.withLockJoining { "ready" } }
        yield()
        release.complete(Unit)
        cancelled.cancel()
        holder.join()
        cancelled.join()
        assertEquals("ready", next.await())
    }

    @Test
    fun atomicSendDoesNotFallBackAfterAtomicSendSucceededInGeneration() = runTest {
        val desktop = FakeDesktop()
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 500.0)
        val client = desktop.client()
        assertTrue(sendChatMessage(client, "First ok").first is Outcome.Ok)
        assertEquals(true, client.supportsAtomicSend)
        val deliveredBefore = desktop.delivered.size

        desktop.atomicSendError = "invalid_request"
        val (result, partial) = sendChatMessage(client, "Refused by new server")
        assertEquals(ErrorCode.InvalidRequest, result.code())
        assertFalse(partial)
        assertEquals(true, client.supportsAtomicSend)
        assertEquals(deliveredBefore, desktop.delivered.size)
    }

    @Test
    fun pressesOnlyTheRealStopControlOrEscape() = runTest {
        val desktop = FakeDesktop()
        desktop.element("phone-off", "Stop phone control", "Button")
        desktop.element("unshare", "Stop sharing", "Button")
        val client = desktop.client()
        assertTrue(stopWork(client) is Outcome.Ok)
        desktop.element("stop", "Stop generating", "Button")
        assertTrue(stopWork(client) is Outcome.Ok)
        assertEquals(listOf(Input("key", key = "escape"), Input("click", "stop")), desktop.delivered)
    }

    @Test
    fun splitsLongTextWithinTheLimitAndCleansPhoneNames() {
        val steps = planTyping("é".repeat(3000))
        assertEquals(2, steps.size)
        assertTrue(steps.all { it is Intent.Type && utf8Length(it.text) <= 4096 })
        assertEquals("Pixel 9", sanitizePhoneName("  Pixel\u0007 9  "))
        assertTrue(utf8Length(sanitizePhoneName("é".repeat(100))) <= 80)
        assertEquals("My phone", sanitizePhoneName("\u0001"))
    }

    @Test
    fun streamsChunkedMediaWithProgressAndFallbackErrors() = runTest {
        val payload = ByteArray(1024) { (it % 251).toByte() }
        val firstChunk = payload.copyOfRange(0, 600)
        val secondChunk = payload.copyOfRange(600, 1024)
        val enc = java.util.Base64.getEncoder()

        val desktop = FakeDesktop().apply {
            onRead = { query ->
                if (query["kind"]?.toString()?.trim('"') == "media") {
                    val offset = query["offset"]?.toString()?.toInt() ?: 0
                    val part = if (offset == 0) firstChunk else secondChunk
                    val next = if (offset == 0) 600 else null
                    kotlinx.serialization.json.buildJsonObject {
                        put("source_kind", kotlinx.serialization.json.JsonPrimitive("recording"))
                        put("id", kotlinx.serialization.json.JsonPrimitive("clip.wav"))
                        put("file_name", kotlinx.serialization.json.JsonPrimitive("clip.wav"))
                        put("mime", kotlinx.serialization.json.JsonPrimitive("audio/wav"))
                        put("media_kind", kotlinx.serialization.json.JsonPrimitive("audio"))
                        put("total_bytes", kotlinx.serialization.json.JsonPrimitive(payload.size))
                        put("duration_ms", kotlinx.serialization.json.JsonPrimitive(1500))
                        put("offset", kotlinx.serialization.json.JsonPrimitive(offset))
                        put("data", kotlinx.serialization.json.JsonPrimitive(enc.encodeToString(part)))
                        put("next", if (next == null) kotlinx.serialization.json.JsonNull else kotlinx.serialization.json.JsonPrimitive(next))
                    }
                } else null
            }
        }
        val received = java.io.ByteArrayOutputStream()
        val progress = mutableListOf<Pair<Long, Long>>()
        val result = desktop.client().fetchMedia(
            source = ChatMediaSource.Recording("kitchen", "clip.wav", 100L),
            onProgress = { done, total -> progress += done to total },
            writeChunk = { received.write(it) },
        )
        assertTrue(result is Outcome.Ok)
        assertEquals(1500L, (result as Outcome.Ok).value.durationMs)
        assertTrue(payload.contentEquals(received.toByteArray()))
        assertEquals(listOf(600L to 1024L, 1024L to 1024L), progress)

        // Older desktop that does not support `media` yields an upgrade hint.
        val older = FakeDesktop().apply { records = emptyMap() }
        val failed = older.client().fetchMedia(
            source = ChatMediaSource.Recording("kitchen", "clip.wav", 100L),
            writeChunk = {},
        )
        assertEquals(ErrorCode.InvalidRequest, failed.code())
    }
}
