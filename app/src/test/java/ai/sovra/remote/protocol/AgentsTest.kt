package ai.sovra.remote.protocol

import ai.sovra.remote.data.AgentCenter
import ai.sovra.remote.data.AgentDrafts
import ai.sovra.remote.data.FailedStart
import ai.sovra.remote.data.NewAgentForm
import ai.sovra.remote.data.PendingStart
import ai.sovra.remote.data.namesTask
import ai.sovra.remote.data.sentKept
import ai.sovra.remote.data.sentNote
import ai.sovra.remote.data.sentTo
import ai.sovra.remote.data.settleDrafts
import ai.sovra.remote.data.startMark
import ai.sovra.remote.ui.GOT_IT
import ai.sovra.remote.ui.LOOKING_AT_AGENTS
import ai.sovra.remote.ui.NOT_READY_YET
import ai.sovra.remote.ui.OPEN_NEEDS_WINDOW
import ai.sovra.remote.ui.OWN_COPY
import ai.sovra.remote.ui.noCopyNote
import ai.sovra.remote.ui.shortenedStepNote
import ai.sovra.remote.ui.stopQuestion
import ai.sovra.remote.ui.SET_UP_FIRST
import ai.sovra.remote.ui.ago
import ai.sovra.remote.ui.chosenHelper
import ai.sovra.remote.ui.offersOwnCopy
import ai.sovra.remote.ui.agentsSummary
import ai.sovra.remote.ui.sessionCount
import ai.sovra.remote.ui.openAgentLine
import ai.sovra.remote.ui.changingNowLine
import ai.sovra.remote.ui.changingNowSpoken
import ai.sovra.remote.ui.goalOf
import ai.sovra.remote.ui.onTheGoal
import ai.sovra.remote.ui.GOAL_IN_LINE
import ai.sovra.remote.ui.shortened
import ai.sovra.remote.ui.spoken
import ai.sovra.remote.ui.startBlocker
import ai.sovra.remote.ui.stateLine
import ai.sovra.remote.ui.questionAnswers
import ai.sovra.remote.ui.HELD_FOR_YOU
import ai.sovra.remote.ui.SEND_NOW
import ai.sovra.remote.ui.spokenMarkdown
import ai.sovra.remote.ui.waitingLine
import ai.sovra.remote.ui.BRING_IN
import ai.sovra.remote.ui.CopyActions
import ai.sovra.remote.ui.SAVE_CHANGES
import ai.sovra.remote.ui.SAVE_CHANGES_ASK
import ai.sovra.remote.ui.blockedSpoken
import ai.sovra.remote.ui.copyActions
import ai.sovra.remote.ui.copyNoteShown
import ai.sovra.remote.ui.filesHeading
import ai.sovra.remote.ui.REMOVE_COPY_AT_COMPUTER
import ai.sovra.remote.ui.SAVE_QUESTION_TITLE
import ai.sovra.remote.ui.needsShowMore
import ai.sovra.remote.ui.NEXT_MESSAGE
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
    private fun card(id: String) = board.agents.single { it.id == id }

    @Test
    fun projectsUseTheOriginalFolderEvenInAWorktreeAndNeverGuessBetweenNames() {
        val shop = AgentProject("/one/shop", "shop", true)
        val other = AgentProject("/two/shop", "shop", false)
        val card = card("login").copy(projectFolder = shop.folder, worktree = "/copies/login")
        val old = card.copy(id = "legacy", projectFolder = null, worktree = null)
        val board = board.copy(agents = listOf(card, old), projects = listOf(shop, other))
        assertEquals(board.agents, board.agentsIn(null))
        assertEquals(listOf(card), board.agentsIn(shop.folder))
        assertTrue(board.agentsIn(other.folder).isEmpty())
        assertTrue(board.agentsIn(card.worktree).isEmpty())
        assertEquals(listOf(old), board.copy(projects = listOf(other)).agentsIn(other.folder))
        assertEquals(shop.folder, board.projectLabel(shop))
        assertEquals("shop", board.copy(projects = listOf(shop)).projectLabel(shop))
    }

    @Test
    fun projectAndCopyPathsSurviveTheWireIndependently() {
        val reply = json("""{"agents":[{"id":"a","state":"working","since_ms":1,"label":"Working","title":"Add search",
            "project":"shop","project_folder":"/two/shop","worktree":"/copies/add search","own_copy":true,"branch":"feature/search"}],
            "total":1,"working":1,"needs_you":0}""")
        val card = parseAgents(reply)!!.agents.single()
        assertEquals("/two/shop", card.projectFolder)
        assertEquals("/copies/add search", card.worktree)
        assertEquals("feature/search", card.branch)
    }

    @Test
    fun theChosenProjectNeverMovesADraftOrGivesAnIndependentWorktreeCopyActions() {
        val center = AgentCenter()
        center.edit { it.copy(project = "/shop", text = "Make the basket clearer") }
        center.message("login", "Keep this")
        center.showProject("/new")
        assertEquals("/shop", center.drafts.value.form.project)
        assertEquals("Keep this", center.drafts.value.messages["login"])
        assertEquals("/new", center.drafts.value.project)
        center.reset()
        assertNull(center.drafts.value.project)
        assertFalse(copyActions(card("deploy").copy(worktree = "/external")).bringIn)
        assertEquals("/home/me/shop", card("login").projectFolder)
        assertEquals("/trees/login", card("login").worktree)
    }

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

    @Test
    fun sendsAWaitingMessageAsTheDesktopReadsIt() {
        assertEquals(
            compact(fixture("agent-send-waiting-request.json")),
            encodeRequest(RemoteOperation.Agent(generation, session, 5, AgentRequest.SendWaiting("search", 7))),
        )
        assertNull(validateAgentRequest(AgentRequest.SendWaiting("search", 7)))
        assertNotNull(validateAgentRequest(AgentRequest.SendWaiting("", 7)))
        assertNotNull(validateAgentRequest(AgentRequest.SendWaiting("search", -1)))
    }

    @Test
    fun readsWhatWaitsToGoToEachAgent() {
        val search = board.agents.single { it.id == "search" }
        assertEquals(1L to 1L, search.waiting to search.held)
        assertEquals(NextMessage(7, held = true, text = "From agent 1: the login box moved"), search.next)
        val login = board.agents.single { it.id == "login" }
        assertEquals(0L to 0L, login.waiting to login.held)
        assertNull(login.next)
        // An older computer sends none of these keys: nothing waits, and the card is still read.
        val old = parseAgents(json("""{"agents":[{"id":"a","title":"T","state":"quiet","label":"Quiet","since_ms":1}],"total":1,"needs_you":0,"working":0}"""))!!.agents.single()
        assertEquals(Triple(0L, 0L, null), Triple(old.waiting, old.held, old.next))
        assertNull(waitingLine(old))
        // A next that cannot be read is left out alone.
        val odd = parseAgents(json("""{"agents":[{"id":"a","title":"T","state":"quiet","label":"Quiet","since_ms":1,"waiting":"2","next":{"id":"x","text":"hi"}}],"total":1,"needs_you":0,"working":0}"""))!!.agents.single()
        assertEquals(0L, odd.waiting)
        assertNull(odd.next)
    }

    @Test
    fun saysWhatWaitsInPlainWords() {
        val card = board.agents.first()
        assertNull(waitingLine(card))
        assertEquals("1 message waiting", waitingLine(card.copy(waiting = 1)))
        assertEquals("2 messages waiting · 1 held for you", waitingLine(card.copy(waiting = 2, held = 1)))
        assertEquals("1 message held for you", waitingLine(card.copy(held = 1)))
        assertEquals("3 messages held for you", waitingLine(card.copy(held = 3)))
        assertEquals("Held for you to pass on", HELD_FOR_YOU)
        assertEquals("Send now", SEND_NOW)
    }

    @Test
    fun aStuckAgentSaysWhyBeforeItsLastWords() {
        val card = board.agents.first().copy(state = AgentState.Stuck, doing = "It stopped answering for 2 minutes.", lastWords = "I'll **fix** it.")
        assertEquals("It stopped answering for 2 minutes.", card.news)
        assertFalse(card.newsIsLastWords)
        // With no reason, its last words are still shown.
        assertEquals("I'll **fix** it.", card.copy(doing = "").news)
        assertTrue(card.copy(state = AgentState.Finished).newsIsLastWords)
        assertFalse(card.copy(state = AgentState.Working).newsIsLastWords)
    }

    @Test
    fun agentWordsAreHeardWithoutTheirMarks() {
        assertEquals("Done: fixed the login page.\nlogin.ts. search.ts", spokenMarkdown("**Done:** fixed the `login` page.\n\n- login.ts\n- search.ts"))
        assertEquals("A, B. 1, 2", spokenMarkdown("| A | B |\n| --- | --- |\n| 1 | 2 |"))
        // An unclosed fence still shows: the rest is code, and nothing is lost.
        assertEquals(listOf(Block.Paragraph("Here:"), Block.Code(null, "let x = 1\nmore")), parseBlocks("Here:\n```\nlet x = 1\nmore"))
        assertEquals("Here:\nlet x = 1 more", spokenMarkdown("Here:\n```\nlet x = 1\nmore"))
    }

    @Test
    fun longWordsStartInABoxWithShowMore() {
        assertFalse(needsShowMore("Short."))
        assertFalse(needsShowMore("x".repeat(280)))
        assertTrue(needsShowMore("x".repeat(281)))
        assertFalse(needsShowMore(List(6) { "line" }.joinToString("\n")))
        assertTrue(needsShowMore(List(7) { "line" }.joinToString("\n")))
        assertEquals("Next message", NEXT_MESSAGE)
    }

    @Test
    fun aGoalMessageSaysItWasAddedToTheGoal() {
        val onGoal = card("search")
        assertNotNull(onGoal.feature)
        assertEquals("Added to its current goal: also cover the search page", sentNote(onGoal, "/goal   also cover the  search page ", null))
        assertEquals("Added to its current goal: also cover it", sentNote(onGoal, "/GOAL also cover it", AgentReply()))
        // Cut to 60 characters, as every sent line is.
        assertEquals("Added to its current goal: " + "x".repeat(60) + "…", sentNote(onGoal, "/goal " + "x".repeat(70), null))
        // The computer's own words win when it sends them.
        assertEquals("Added to its current goal: cover search.", sentNote(onGoal, "/goal cover search", AgentReply("Added to its current goal: cover search.")))
        // No goal, a bare /goal or anything else: an ordinary message.
        val alone = card("tests")
        assertNull(alone.feature)
        assertEquals("Sent: “/goal cover search”.", sentNote(alone, "/goal cover search", null))
        assertEquals("Sent: “/goal”. It reads this when its current step ends.", sentNote(onGoal, "/goal", null))
        assertEquals("Sent: “/goals are nice”. It reads this when its current step ends.", sentNote(onGoal, "/goals are nice", null))
        // The reply's note is read, and a blank one is none.
        assertEquals(AgentReply("Added."), AgentReply.from(json("""{"note":" Added. "}""")))
        assertEquals(AgentReply(), AgentReply.from(json("""{"note":" "}""")))
        assertEquals(AgentReply(), AgentReply.from(json("""{"ok":true}""")))
    }

    @Test
    fun bringInRequestsMatchTheDesktopFixtures() {
        assertEquals(compact(fixture("agent-bring-in-request.json")), encodeRequest(RemoteOperation.Agent(generation, session, 6, AgentRequest.BringIn("header"))))
        assertEquals(compact(fixture("agent-fit-to-project-request.json")), encodeRequest(RemoteOperation.Agent(generation, session, 7, AgentRequest.FitToProject("header"))))
        assertEquals(
            compact(fixture("agent-save-project-changes-request.json")),
            encodeRequest(RemoteOperation.Agent(generation, session, 8, AgentRequest.SaveProjectChanges("cart", listOf("notes.txt", "src/cart.js")))),
        )
        assertNull(validateAgentRequest(AgentRequest.SaveProjectChanges("cart", listOf("notes.txt"))))
        for (bad in listOf(emptyList(), listOf("/etc/passwd"), listOf("-rf"), listOf("a/../b"), listOf("a\nb"), List(201) { "f$it" })) {
            assertNotNull(bad.toString(), validateAgentRequest(AgentRequest.SaveProjectChanges("cart", bad)))
        }
        assertNotNull(validateAgentRequest(AgentRequest.BringIn("")))
    }

    @Test
    fun readsWhatStandsBetweenAnAgentsCopyAndTheProject() {
        val header = card("header")
        assertEquals(true, header.toBringIn)
        assertEquals("clash", header.blocked!!.kind)
        assertEquals(listOf("src/header.html", "src/site.css"), header.blocked!!.files)
        assertEquals(listOf("Fix the login page"), header.blocked!!.agents)
        assertNull(header.blocked!!.question)
        val cart = card("cart")
        assertTrue(cart.blocked!!.unsaved)
        assertEquals(listOf("notes.txt", "src/cart.js"), cart.blocked!!.files)
        assertTrue(cart.blocked!!.question!!.startsWith("Save these changes in “shop”?"))
        assertEquals(false, cart.copyNote!!.ok)
        assertTrue(cart.copyNote!!.text.startsWith("Bringing this work in stopped part way"))
        val footer = card("footer")
        assertTrue(footer.behind)
        assertNull(footer.blocked)
        val deploy = card("deploy")
        assertEquals("qwen3-coder" to "Think hard", deploy.model to deploy.thinking)
        assertNull(deploy.toBringIn)
        // A stuck agent sends no last words: its reason is the news.
        assertTrue(deploy.news.startsWith("The AI service sent nothing for 2 minutes"))
        assertFalse(deploy.newsIsLastWords)
        assertEquals(NextMessage(9, held = true, text = "From agent 5: run this first\n```sh\nnpm run build\n```"), deploy.next)
        // An agent in the project itself, and an own copy from an older computer, have none of it.
        val tests = card("tests")
        assertEquals(Triple(null, false, null), Triple(tests.toBringIn, tests.behind, tests.blocked))
        val old = parseAgents(json("""{"agents":[{"id":"a","title":"T","own_copy":true,"state":"finished","label":"Finished","since_ms":1}],"total":1,"needs_you":0,"working":0}"""))!!.agents.single()
        assertEquals(CopyActions(), copyActions(old))
        assertNull(old.copyNote)
        // A blocked this version cannot read is left out alone.
        val odd = parseAgents(json("""{"agents":[{"id":"a","title":"T","own_copy":true,"to_bring_in":true,"blocked":{"kind":"clash"},"state":"finished","label":"Finished","since_ms":1}],"total":1,"needs_you":0,"working":0}"""))!!.agents.single()
        assertNull(odd.blocked)
        assertEquals(true, odd.toBringIn)
    }

    @Test
    fun offersOnlyWhatTheComputersWindowWould() {
        // A clash: bring in, and one button that asks it to fit its work.
        assertEquals(CopyActions(bringIn = true, fit = "Ask Write the header to fit its work to the project"), copyActions(card("header")))
        // Behind, with nothing in the way: the same button updates the copy.
        assertEquals(CopyActions(bringIn = true, fit = "Update this copy from the project"), copyActions(card("footer")))
        // Unsaved changes the computer showed in full: Save these changes…, behind its question.
        assertEquals(CopyActions(bringIn = true, save = true), copyActions(card("cart")))
        // Without the question, saving is done at the computer.
        val cart = card("cart")
        assertEquals(CopyActions(bringIn = true, saveAtComputer = true), copyActions(cart.copy(blocked = cart.blocked!!.copy(question = null))))
        assertEquals(CopyActions(bringIn = true, saveAtComputer = true), copyActions(cart.copy(blocked = cart.blocked!!.copy(files = listOf("../x")))))
        // Nothing for the agent's own work while it works or waits for the person: the computer
        // would refuse it then. Saving is about the project folder, so it stays, as on iPhone.
        for (state in listOf(AgentState.Working, AgentState.NeedsYou)) {
            assertEquals(CopyActions(), copyActions(card("header").copy(state = state)))
            assertEquals(CopyActions(), copyActions(card("footer").copy(state = state)))
            assertEquals(CopyActions(save = true), copyActions(card("cart").copy(state = state)))
            assertEquals(CopyActions(), copyActions(card("footer").copy(state = state, toBringIn = false, behind = false)))
        }
        assertEquals(CopyActions(), copyActions(card("search")))
        // In the project itself: nothing. All its work is in: removing the copy is at the computer.
        assertEquals(CopyActions(), copyActions(card("tests")))
        assertEquals(CopyActions(removeAtComputer = true), copyActions(card("header").copy(toBringIn = false, blocked = null)))
        assertEquals(CopyActions(fit = "Update this copy from the project"), copyActions(card("footer").copy(toBringIn = false)))
        assertEquals("To remove its own copy, use your computer.", REMOVE_COPY_AT_COMPUTER)
        assertEquals("Save the project's changes?", SAVE_QUESTION_TITLE)
        // The result line is shown, but not twice when it is the reason itself.
        assertEquals(card("cart").copyNote, copyNoteShown(card("cart")))
        assertNull(copyNoteShown(card("header")))
        assertNotNull(copyNoteShown(card("header").copy(blocked = null)))
        assertEquals("Bring into project", BRING_IN)
        assertEquals("Save these changes…", SAVE_CHANGES_ASK)
        assertEquals("Save these changes", SAVE_CHANGES)
        assertEquals("Files (2)", filesHeading(2))
        assertEquals(
            card("header").blocked!!.words + " Files: src/header.html, src/site.css.",
            blockedSpoken(card("header").blocked!!),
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
        assertEquals(listOf("login", "prices", "deploy", "footer", "cart", "header", "tests", "search"), board.agents.map { it.id })
        assertEquals(Triple(8L, 2L, 1L), Triple(board.total, board.needsYou, board.working))
        val login = board.agents[0]
        assertEquals("Needs you", login.label)
        assertEquals(AgentAsk.Step("npm install", "Run npm install", null), login.asks.single())
        assertTrue(login.ownCopy)
        assertNull(login.plan)
        val question = (card("prices").asks.single() as AgentAsk.Question).questions.single()
        assertEquals("Which currency should prices use?", question.question)
        assertEquals(listOf("Dirham", "Dollar"), question.options.map { it.label })
        assertEquals(1L to 2L, card("search").plan)
        assertEquals(listOf(null, "claude", "codex"), board.helpers.map { it.id })
        assertEquals(AgentProject("/home/me/shop", "shop", false, canCopy = true), board.projects.single())
        assertNull(parseAgents(json("""{"agents":"none"}""")))
    }

    private fun boardWith(extra: String) = parseAgents(json("""{"agents":[],"total":0,"needs_you":0,"working":0$extra}"""))!!

    @Test
    fun offersACopyUnlessTheComputerSaysTheProjectCannotBeCopied() {
        fun project(extra: String) = boardWith(""","projects":[{"folder":"/p","name":"p","busy":false$extra}]""").projects.single()
        assertEquals(true, project(""","can_copy":true""").canCopy)
        assertEquals(false, project(""","can_copy":false""").canCopy)
        // An older computer does not say, and one that says something else is not believed.
        assertNull(project("").canCopy)
        assertNull(project(""","can_copy":"false"""").canCopy)
        assertNull(project(""","can_copy":null""").canCopy)
        assertTrue(offersOwnCopy(project(""","can_copy":true""")))
        assertTrue(offersOwnCopy(project("")))
        assertFalse(offersOwnCopy(project(""","can_copy":false""")))
        assertFalse(offersOwnCopy(null))
        // The note names the project, and says what a busy one means for the new agent.
        assertEquals(
            "shop can’t give sessions their own copy yet. Start a session in it from your computer, and Sovra will offer to set that up.",
            noCopyNote("shop", busy = false),
        )
        assertEquals(
            "shop can’t give sessions their own copy yet. Start a session in it from your computer, and Sovra will offer to set that up." +
                " Another session is running there now, so this one will work in the same folder.",
            noCopyNote("shop", busy = true),
        )
        assertTrue(noCopyNote(" ", busy = false).startsWith("This project can’t give sessions their own copy yet."))
        // The switch says what the computer's own switch says.
        assertEquals("Give it its own copy of the project", OWN_COPY)
    }

    @Test
    fun aProjectRowWithoutANameOrBusyIsStillRead() {
        // One row that says less never costs the list, the agents or the helpers.
        val read = boardWith(""","projects":[{"folder":"/a"},{"folder":"/b","name":"b","busy":true,"can_copy":false}],"helpers":[{"id":null,"name":"Sovra"}]""")
        assertEquals(listOf(AgentProject("/a", "/a", false), AgentProject("/b", "b", true, canCopy = false)), read.projects)
        assertEquals(listOf("Sovra"), read.helpers.map { it.name })
        // A name of nothing but spaces is no name either.
        val blank = boardWith(""","projects":[{"folder":"/a","name":""},{"folder":"/b","name":"  "}]""")
        assertEquals(listOf("/a", "/b"), blank.projects.map { it.name })
    }

    @Test
    fun saysTheAgentPagesWordsAsDecidedForBothPhones() {
        assertEquals("This is shortened. Open it to see the whole step before you allow it.", shortenedStepNote(canOpen = true))
        assertEquals("This is shortened. The whole step can be read in Sovra on your computer once its window is open.", shortenedStepNote(canOpen = false))
        // Open stays on the card while the window is closed, and says why it waits.
        assertEquals("Not available. Sovra’s window is closed on your computer", OPEN_NEEDS_WINDOW)
        assertEquals("Looking at your sessions…", LOOKING_AT_AGENTS)
        assertEquals("Got it", GOT_IT)
        assertEquals("Not ready yet", NOT_READY_YET)
        // Stop names the agent by its number; one from a computer that sends none is "this session".
        val numbered = board.agents.first().copy(number = 3)
        assertEquals("Stop session 3?", stopQuestion(numbered))
        assertEquals("Stop this session?", stopQuestion(numbered.copy(number = null)))
    }

    @Test
    fun listsHelpersThatAreNotReadyApartFromTheOnesToChoose() {
        // The computer's fixture: three ready, three to set up.
        assertEquals(listOf("Sovra", "Claude", "Codex"), board.helpers.map { it.name })
        assertEquals(
            listOf(
                HelperToSetUp("grok", "Grok", "not_installed", "Not on this computer"),
                HelperToSetUp("opencode", "OpenCode", "not_installed", "Not on this computer"),
                HelperToSetUp("antigravity", "Antigravity", "not_installed", "Not on this computer"),
            ),
            board.helpersToSetUp,
        )
        assertEquals("Set this up on your computer first.", SET_UP_FIRST)
        // An older computer sends no such list: nothing more is shown, and the read still works.
        assertEquals(emptyList<HelperToSetUp>(), boardWith(""","helpers":[{"id":null,"name":"Sovra"}]""").helpersToSetUp)
        assertEquals(emptyList<HelperToSetUp>(), boardWith(""","helpers_to_set_up":"none"""").helpersToSetUp)
        // The computer's own words are shown; ours only when it sent none. A row that cannot be read is left out.
        val read = boardWith(""","helpers":[{"id":null,"name":"Sovra"}],"helpers_to_set_up":[
            {"id":"claude","name":"Claude","state":"needs_sign_in","label":"Sign in first"},
            {"id":"codex","name":"Codex","state":"needs_sign_in"},
            {"id":"grok","name":"Grok","state":"not_installed","label":""},
            {"id":"later","name":"Later","state":"something_new"},
            {"name":"No id","state":"not_installed"},
            {"id":"x","state":"not_installed"}]""")
        assertEquals(listOf("Sign in first", "Needs sign-in", "Not on this computer", "Not ready yet"), read.helpersToSetUp.map { it.label })
        // None of them is ever among the choices.
        assertEquals(listOf("Sovra"), read.helpers.map { it.name })
    }

    @Test
    fun antigravityIsOfferedOnlyWhileTheComputerListsItAsReady() = runTest {
        val ready = boardWith(""","helpers":[{"id":null,"name":"Sovra"},{"id":"antigravity","name":"Antigravity"}]""")
        val helper = checkNotNull(chosenHelper(ready, "antigravity"))
        assertEquals("Antigravity", helper.name)
        assertEquals(listOf("Sovra", "Antigravity"), ready.codeHelpers().map { it.name })
        assertEquals("""{"act":"start","project":"/shop","text":"Search","helper":"antigravity","own_copy":true}""",
            AgentRequest.Start("/shop", "Search", helper.id, true).toJson().toString())
        val kept = AgentDrafts(form = NewAgentForm(text = "Search", helper = helper.key))
        assertEquals(kept.form, settleDrafts(kept, ready, null, 0).form)
        assertEquals(kept.form.copy(helper = null), settleDrafts(kept, board, null, 0).form)
        assertFalse(helper in board.codeHelpers())
        // Two identical display names would leave people guessing which helper was picked.
        assertEquals(listOf("Sovra"), ready.copy(helpers = ready.helpers + AgentHelper("other", "Antigravity")).codeHelpers().map { it.name })
        val desktop = FakeDesktop().apply {
            codeSession = "garden"
            onRead = { json(fixture("agents-response.json")) }
        }
        desktop.element("root", CODE_WORKSPACE, "Group")
        val picker = desktop.element("who", "Who does the coding: Sovra", "ComboBox")
        val result = chooseCodeHelper(desktop.client(), picker.ref(), helper, "garden")
        assertTrue(result is Outcome.Failed)
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun helperSwitchTargetsOneSessionWithoutAnyKeyboardInput() = runTest {
        val ready = json("""{"agents":[],"total":0,"needs_you":0,"working":0,"helpers":[{"id":null,"name":"Sovra"},{"id":"antigravity","name":"Antigravity"}]}""")
        val desktop = FakeDesktop().apply {
            codeSession = "garden"
            onRead = { ready }
        }
        desktop.element("root", CODE_WORKSPACE, "Group")
        val picker = desktop.element("who", "Who does the coding: Sovra", "ComboBox")
        val sent = mutableListOf<JsonObject>()
        desktop.onAgent = { sent += it; null }
        val helper = AgentHelper("antigravity", "Antigravity")
        val client = desktop.client()
        assertTrue(chooseCodeHelper(client, picker.ref(), helper, "garden") is Outcome.Ok)
        assertEquals(listOf(json("""{"act":"set_helper","agent":"garden","helper":"antigravity"}""")), sent)
        assertTrue(desktop.delivered.isEmpty())
        // A different agent can show exactly the same Who row when the helper list comes back.
        desktop.onRead = { desktop.codeSession = "shop"; ready }
        assertTrue(chooseCodeHelper(client, picker.ref(), helper, "garden") is Outcome.Failed)
        assertTrue(chooseCodeHelper(client, picker.ref(), helper, null) is Outcome.Failed)
        assertEquals(1, sent.size)
        val changed = picker.copy(label = "Who does the coding: Antigravity")
        desktop.replace(picker, changed)
        assertTrue(chooseCodeHelper(client, picker.ref(), helper, "shop") is Outcome.Failed)
        assertEquals(1, sent.size)
        val builtIn = AgentHelper(null, "Sovra")
        assertTrue(chooseCodeHelper(client, changed.ref(), builtIn, "shop") is Outcome.Ok)
        assertEquals(json("""{"act":"set_helper","agent":"shop","helper":"sovra"}"""), sent.last())
        // Older desktops may reject this operation. Preserve the draft and never fall back to typing.
        desktop.onAgent = null
        val rejected = chooseCodeHelper(client, changed.ref(), builtIn, "shop")
        assertTrue(rejected is Outcome.Failed && rejected.code == ErrorCode.InvalidRequest && rejected.message.contains("update Sovra"))
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun oneHelperRowThatCannotBeReadDropsOnlyThatRow() {
        val read = boardWith(""","helpers":[{"id":null,"name":"Sovra"},{"id":"claude","name":"Claude"}],"helpers_to_set_up":[
            {"id":"grok","name":"Grok","state":"needs_sign_in","label":"Sign in first"},
            "words", 7, null, ["a"],
            {"id":"later","name":"Later","state":"something_new","label":"Soon"},
            {"id":"claude","name":"Claude","state":"needs_sign_in","label":"Sign in first"},
            {"id":"","name":"Nameless","state":"not_installed","label":"x"}]""")
        // What is not a row is left out by itself, and so is a row without an id. A helper that
        // is ready is never listed as not ready as well.
        assertEquals(listOf("grok", "later"), read.helpersToSetUp.map { it.id })
        assertEquals(listOf("Sovra", "Claude"), read.helpers.map { it.name })
        assertEquals(emptyList<HelperToSetUp>(), boardWith(""","helpers_to_set_up":null""").helpersToSetUp)
    }

    @Test
    fun aKeptHelperThatIsNoLongerReadyIsClearedFromTheForm() {
        // Kept by the helper's id, as the choice is.
        val kept = AgentDrafts(form = NewAgentForm(text = "Fix it", helper = "grok"))
        // The computer lists Grok as not ready now: the form no longer holds it, so it cannot
        // come back as the choice by itself later.
        assertNull(settleDrafts(kept, board, null, 0).form.helper)
        assertEquals("Fix it", settleDrafts(kept, board, null, 0).form.text)
        // One that is ready stays, and so does everything before the computer has answered.
        val ready = AgentDrafts(form = NewAgentForm(helper = "codex"))
        assertEquals("codex", settleDrafts(ready, board, null, 0).form.helper)
        // Sovra's own helper has no id: its choice is kept as the empty key, and stays.
        assertEquals("", settleDrafts(AgentDrafts(form = NewAgentForm(helper = "")), board, null, 0).form.helper)
        assertEquals("grok", settleDrafts(kept, null, null, 0).form.helper)
        // Still reading its saved agents, or no helpers listed at all: nothing is concluded.
        assertEquals("grok", settleDrafts(kept, board.copy(loading = true), null, 0).form.helper)
        assertEquals("grok", settleDrafts(kept, board.copy(helpers = emptyList()), null, 0).form.helper)
    }

    @Test
    fun aHelperThatStoppedBeingReadyIsNotStartedWith() {
        assertEquals("Sovra", chosenHelper(board, null)?.name)
        assertEquals("Codex", chosenHelper(board, "codex")?.name)
        // Picked earlier and kept with the form, but the computer now lists it as not ready.
        assertEquals("Sovra", chosenHelper(board, "grok")?.name)
        assertNull(chosenHelper(board.copy(helpers = emptyList()), "codex"))
    }

    @Test
    fun aHelperIsChosenByItsIdNeverByItsName() {
        // Two ready helpers the computer gave the same name are two choices.
        val twins = board.copy(helpers = listOf(AgentHelper(null, "Sovra"), AgentHelper("one", "Claude"), AgentHelper("two", "Claude")))
        assertEquals("one", chosenHelper(twins, "one")?.id)
        assertEquals("two", chosenHelper(twins, "two")?.id)
        assertEquals(listOf("", "one", "two"), twins.helpers.map { it.key })
        // A name is not a choice, also when it reads like one.
        assertEquals("Sovra", chosenHelper(twins, "Claude")?.name)
        // Sovra's own helper, which has no id, can be picked when it is not the first.
        val last = board.copy(helpers = listOf(AgentHelper("one", "Claude"), AgentHelper(null, "Sovra")))
        assertEquals("Sovra", chosenHelper(last, "")?.name)
        assertEquals("Claude", chosenHelper(last, null)?.name)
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
            listOf(
                AgentGroup.NeedsYou to listOf("login", "prices"), AgentGroup.Working to listOf("search"), AgentGroup.Stuck to listOf("deploy"),
                AgentGroup.Finished to listOf("footer", "cart", "header", "tests"),
            ),
            groupAgents(board.agents).map { (group, agents) -> group to agents.map { it.id } },
        )
        assertEquals("0 sessions", sessionCount(0))
        assertEquals("1 session", sessionCount(1))
        assertEquals("2 sessions", sessionCount(2))
        assertEquals("2 need you · 1 working", agentsSummary(board))
        assertEquals("1 needs you", agentsSummary(board.copy(needsYou = 1, working = 0)))
        assertEquals("No sessions yet", agentsSummary(board.copy(needsYou = 0, working = 0, total = 0)))
    }

    private fun read(card: String) =
        parseAgents(json("""{"agents":[{"id":"a","title":"t","state":"working","label":"Working","since_ms":1$card}],"total":1,"needs_you":0,"working":1}"""))!!.agents.single()

    @Test
    fun readsTheSharedGoalAndWhatIsChangingNow() {
        val search = board.agents.single { it.id == "search" }
        assertEquals(AgentFeature("shop-search", "Let people find things in the shop"), search.feature)
        assertEquals(ChangingNow(1), search.changingNow)
        // Agents on their own, and nothing changing, have neither.
        for (agent in board.agents.filter { it.id != "search" }) {
            assertNull(agent.feature)
            assertNull(agent.changingNow)
        }
        // An older computer sends neither key.
        assertNull(read("").feature)
        assertNull(read("").changingNow)
        // A bad value drops only that field, never the card.
        for (bad in listOf("null", "\"x\"", "[]", "{}", "{\"id\":\"\",\"goal\":\"g\"}", "{\"id\":\"f\",\"goal\":\"  \"}", "{\"id\":3,\"goal\":\"g\"}")) {
            val card = read(",\"feature\":$bad,\"changing_now\":$bad")
            assertEquals("t", card.title)
            assertNull(bad, card.feature)
            assertNull(bad, card.changingNow)
        }
        assertNull(read(",\"changing_now\":-2").changingNow)
        assertNull(read(",\"changing_now\":\"3\"").changingNow)
        assertEquals(ChangingNow(4), read(",\"changing_now\":4").changingNow)
        // A list of paths is read too; what is not a path is left out.
        assertEquals(ChangingNow(2, listOf("src/a.rs", "b.rs")), read(",\"changing_now\":[\"src/a.rs\",7,\"b.rs\",\"\"]").changingNow)
    }

    @Test
    fun groupsAgentsThatShareAGoal() {
        // Without a goal the page is exactly as before.
        val plain = board.copy(agents = board.agents.map { it.copy(feature = null) })
        assertEquals(
            listOf(
                "Needs you · 2" to listOf("login", "prices"), "Working · 1" to listOf("search"), "Couldn’t finish · 1" to listOf("deploy"),
                "Finished · 4" to listOf("footer", "cart", "header", "tests"),
            ),
            agentSections(plain.agents).map { it.title to it.agents.map(AgentCard::id) },
        )
        assertEquals(
            listOf(
                "Goal: Let people find things in the shop" to listOf("search"), "Needs you · 2" to listOf("login", "prices"),
                "Couldn’t finish · 1" to listOf("deploy"), "Finished · 4" to listOf("footer", "cart", "header", "tests"),
            ),
            agentSections(board.agents).map { it.title to it.agents.map(AgentCard::id) },
        )
        // Two goals keep the computer's order; inside one, who needs the person comes first.
        val shop = AgentFeature("shop", "Open the shop")
        val blog = AgentFeature("blog", "Start a blog")
        val agents = listOf(
            card("tests").copy(id = "w1", feature = blog),
            card("search").copy(id = "w2", feature = shop),
            board.agents[0].copy(id = "n1", feature = shop),
            card("tests").copy(id = "f1"),
        )
        assertEquals(
            listOf("Goal: Start a blog" to listOf("w1"), "Goal: Open the shop" to listOf("n1", "w2"), "Finished · 1" to listOf("f1")),
            agentSections(agents).map { it.title to it.agents.map(AgentCard::id) },
        )
        assertEquals(agentSections(agents).map { it.key }.distinct().size, 3)
    }

    @Test
    fun saysTheGoalWhereNoHeadingShowsIt() {
        assertEquals("On the goal: Let people find things in the shop", onTheGoal(goalOf(board, "search")!!))
        assertNull(goalOf(board, "login"))
        assertNull(goalOf(board, null))
        assertNull(goalOf(null, "search"))
        assertNull(goalOf(board, "gone"))
    }

    @Test
    fun saysWhatAnAgentIsChangingNow() {
        val search = board.agents.single { it.id == "search" }
        assertEquals("Changing now: 1 file", changingNowLine(search))
        assertEquals("Changing now: 3 files", changingNowLine(search.copy(changingNow = ChangingNow(3))))
        assertNull(changingNowLine(search.copy(changingNow = null)))
        val five = search.copy(changingNow = ChangingNow(5, listOf("src/a.rs", "lib/b.rs", "c.rs", "d.rs", "e.rs")))
        assertEquals("Changing now: a.rs, b.rs and 3 more", changingNowLine(five))
        assertEquals("Changing now: src/a.rs, lib/b.rs and 3 more", changingNowSpoken(five))
        assertEquals("Changing now: a.rs and b.rs", changingNowLine(search.copy(changingNow = ChangingNow(2, listOf("src/a.rs", "b.rs")))))
        assertEquals("Changing now: a.rs", changingNowLine(search.copy(changingNow = ChangingNow(1, listOf("src/a.rs")))))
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
        val search = card("search")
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
        // A computer from before the key says nothing: its `since_ms` is the time, as it always was.
        val older = read(row.replace(",\"last_active_ms\":null", "").replace("\"since_ms\":1", "\"since_ms\":${now - 5 * 60_000}"))
        assertEquals(now - 5 * 60_000, older.lastActiveMs)
        assertEquals("Earlier · 5 min", stateLine(older, now))
        assertEquals(7L, read(row.replace("null", "7")).lastActiveMs)
    }

    @Test
    fun namesTheAgentWhoseConversationIsOpen() {
        assertEquals("Session 3 · Search box · Sovra · Goal: Let people find things in the shop", openAgentLine(board, "search"))
        assertEquals("Session 1 · Fix the login page · Claude", openAgentLine(board, "login"))
        val long = board.copy(agents = board.agents.map { it.copy(feature = it.feature?.copy(goal = "Let people find anything in the whole shop by typing a few words")) })
        assertEquals("Session 3 · Search box · Sovra · Goal: Let people find anything in the whole…", openAgentLine(long, "search"))
        assertEquals("abc", shortened(" abc ", 5))
        assertEquals("abcde…", shortened("abcdefgh", 5))
        val unnumbered = board.copy(agents = board.agents.map { it.copy(number = null, helper = "", feature = null) })
        assertEquals("Session · Search box", openAgentLine(unnumbered, "search"))
        assertNull(openAgentLine(board, "someone else"))
        assertNull(openAgentLine(board, null))
        assertNull(openAgentLine(null, "search"))
        assertEquals("Session 3, Search box", spoken(card("search")))
    }

    /**
     * The same table as the iPhone's `shortGoal`: up to 40 characters as a person counts them,
     * a word ending exactly at 40 is kept, otherwise the cut is at the last space, and only a
     * goal with no space at all is cut inside a word.
     */
    @Test
    fun shortensAGoalAsTheIPhoneDoes() {
        val table = listOf(
            "Let people find things in the shop" to "Let people find things in the shop",
            "Let people find things in the shop quick" to "Let people find things in the shop quick",
            "Let people find things in the shop quick and easy" to "Let people find things in the shop quick…",
            "Let people find anything in the shop by typing a few words" to "Let people find anything in the shop by…",
            "Refactor internationalisationconfigurationloader" to "Refactor…",
            "a".repeat(45) to "a".repeat(40) + "…",
            "  Let   people\n find things\tin the shop  " to "Let people find things in the shop",
            "Fix the 👨‍👩‍👧‍👦 family page so everyone sees their photos" to "Fix the 👨‍👩‍👧‍👦 family page so everyone sees…",
            // A letter with a separate accent mark is one character, and a no-break space is a space.
            "Cafe\u0301\u00A0menu " + "e\u0301".repeat(30) + " more" to "Cafe\u0301 menu " + "e\u0301".repeat(30) + "…",
        )
        for ((goal, shown) in table) assertEquals(goal, shown, shortened(goal, GOAL_IN_LINE))
    }

    @Test
    fun saysWhyStartIsUnavailable() {
        assertNull(startBlocker(connected = true, projects = 1, placed = true, words = "Add a search box"))
        assertEquals("Your computer is not connected right now. Start works again when it is.", startBlocker(false, 1, true, "Add"))
        assertEquals(
            "No project is open on your computer yet. Tap “Choose a folder…” to pick where to work.",
            startBlocker(true, 0, false, "Add"),
        )
        assertEquals("Choose a project above first.", startBlocker(true, 2, false, "Add"))
        assertEquals("Write what you want done first.", startBlocker(true, 1, true, "  "))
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

    private fun failed(title: String, at: Long, count: Long = 1) =
        DesktopNotice("agent-start", "agent", NoticePriority.High, "$title couldn’t start", "This folder has nothing saved to copy yet.", at, false, count, null)
    private fun inbox(vararg items: DesktopNotice) = DesktopInbox(items.toList(), 0, items.size.toLong())
    private fun start(text: String, inbox: DesktopInbox? = null, atMs: Long = 1_000, form: NewAgentForm = NewAgentForm()) =
        PendingStart(form.copy(text = text), board.agents.map { it.id }, startMark(inbox), atMs)
    private fun added(id: String, title: String) = board.copy(agents = board.agents + board.agents[0].copy(id = id, title = title))

    @Test
    fun knowsTheNameTheComputerGivesATask() {
        assertTrue(namesTask("Add search", "Add search"))
        assertTrue(namesTask("Fix the login page", "# Fix the `login` page\nmore"))
        // Long tasks are cut at a word and end with "…".
        assertTrue(namesTask("Add a search box to the shop page that finds things…", "Add a search box to the shop page that finds things, by name and by price"))
        assertTrue(namesTask("New session", "###"))
        assertTrue(namesTask("New agent", "###"))
        assertFalse(namesTask("Fix login", "Add search"))
        assertFalse(namesTask("…", "Add search"))
        assertFalse(namesTask("", "Add search"))
    }

    @Test
    fun keepsANewAgentsFormUntilItShowsOrFails() {
        val before = inbox(failed("Add search", 10))
        val form = NewAgentForm(project = "/home/me/shop", helper = "codex", ownCopy = true)
        val pending = start("Add search", before, form = form)
        val kept = AgentDrafts(starts = listOf(pending))
        // Nothing yet: it waits. A failure that was there before this start is not about it.
        assertEquals(kept, settleDrafts(kept, board, before, 2_000))
        assertEquals(kept, settleDrafts(kept, null, null, 2_000))
        // The new agent is on the board: nothing more to keep.
        assertEquals(AgentDrafts(), settleDrafts(kept, added("new", "Add search"), before, 2_000))
        // The computer says it could not start: its reason, with everything that was sent.
        val again = failed("Add search", 20, count = 2)
        val told = settleDrafts(kept, board, inbox(again), 2_000)
        assertEquals(AgentDrafts(failed = listOf(FailedStart(pending.form, again.title, again.body))), told)
        assertEquals("/home/me/shop", told.failed.single().form.project)
        // It stays until the person acts on it, whatever the computer says next.
        assertEquals(told, settleDrafts(told, board, inbox(failed("Other", 30, count = 3)), 2_000 + PendingStart.KEEP_MS))
        // Much later, a failed start is somebody else's.
        assertEquals(AgentDrafts(), settleDrafts(kept, board, inbox(again), 1_000 + PendingStart.KEEP_MS))
        // A computer that words its notice differently: still this start, when it is the only one.
        val reworded = again.copy(title = "Could not start: Add search")
        assertEquals(1, settleDrafts(kept, board, inbox(reworded), 2_000).failed.size)
        assertNull(startMark(inbox()))
        assertNull(startMark(null))
    }

    @Test
    fun tellsTwoStartsApart() {
        val first = start("Add search")
        val second = start("Fix login", atMs = 1_500)
        val kept = AgentDrafts(starts = listOf(first, second))
        // The first one's copy fails while the second starts: the failure carries the first one's words.
        val told = settleDrafts(kept, added("new", "Fix login"), inbox(failed("Add search", 20)), 2_000)
        assertEquals(emptyList<PendingStart>(), told.starts)
        assertEquals("Add search", told.failed.single().form.text)
        // A failure about neither is left alone.
        assertEquals(kept, settleDrafts(kept, board, inbox(failed("Tidy up", 20)), 2_000))
        // The same words twice: one new agent answers one start, and one failure the other.
        val twice = AgentDrafts(starts = listOf(first, first.copy(atMs = 1_500)))
        val one = settleDrafts(twice, added("new", "Add search"), null, 2_000)
        assertEquals(1, one.starts.size)
        assertEquals(one, settleDrafts(one, added("new", "Add search"), null, 2_500))
        val other = settleDrafts(one, added("new", "Add search"), inbox(failed("Add search", 20)), 3_000)
        assertEquals(0, other.starts.size)
        assertEquals(1, other.failed.size)
        // One failure is one start's: the second waits for its own.
        val both = settleDrafts(twice, board, inbox(failed("Add search", 20)), 2_000)
        assertEquals(1, both.starts.size)
        assertEquals(1, both.failed.size)
        assertEquals(both, settleDrafts(both, board, inbox(failed("Add search", 20)), 2_500))
    }

    @Test
    fun anAgentSomebodyElseStartedAnswersNoStart() {
        val kept = AgentDrafts(starts = listOf(start("Add search")))
        // Started at the computer, or moved into the list from further down.
        val unrelated = added("theirs", "Tidy the readme")
        assertEquals(kept, settleDrafts(kept, unrelated, null, 2_000))
        // So its later failure is still shown.
        assertEquals(1, settleDrafts(kept, unrelated, inbox(failed("Add search", 20)), 3_000).failed.size)
    }

    @Test
    fun aWorkingAgentsSentLineOutlivesWhatItSaysBetweenSteps() {
        val working = card("search").copy(state = AgentState.Working, steps = 4, lastWords = "Looking at the page")
        val note = sentTo(working, "also add tests")
        assertEquals("Sent: “also add tests”. It reads this when its current step ends.", note.note)
        // It says something new before its next step: the message still waits.
        val talking = working.copy(lastWords = "Now I’ll update the styles", steps = 5)
        val later = sentKept(note, talking)
        assertEquals(note.note, later?.note)
        // It asks for an OK on the way: still the same turn.
        assertNotNull(sentKept(later!!, talking.copy(state = AgentState.NeedsYou, sinceMs = 9, steps = 6)))
        // Its steps start again: the next turn, which begins with the message.
        assertNull(sentKept(later, talking.copy(steps = 0)))
        // It stopped or finished.
        assertNull(sentKept(later, talking.copy(state = AgentState.Finished)))
        assertNull(sentKept(later, talking.copy(state = AgentState.Quiet)))
        // An agent that was not working starts on it at once: the line goes when it says something new.
        val done = working.copy(state = AgentState.Finished, lastWords = "All done")
        val carry = sentTo(done, "carry on")
        assertEquals("Sent: “carry on”.", carry.note)
        assertNotNull(sentKept(carry, done.copy(state = AgentState.Working, steps = 0)))
        assertNull(sentKept(carry, done.copy(state = AgentState.Working, lastWords = "On it")))
        // Kept by agent, dropped with the agent.
        val kept = AgentDrafts(sent = mapOf(working.id to note, "gone" to note))
        val next = settleDrafts(kept, board.copy(agents = listOf(talking)), null, 0)
        assertEquals(setOf(working.id), next.sent.keys)
        assertEquals(5L, next.sent.getValue(working.id).steps)
        assertEquals(kept, settleDrafts(kept, null, null, 0))
    }

    @Test
    fun whatWasWrittenOutlivesTheAgentsPage() = runTest {
        // Nothing here is held by a screen: the page can close and open again and read the same.
        var notices = "[]"
        var agents = json(fixture("agents-response.json"))
        val desktop = FakeDesktop().also {
            it.onRead = { query ->
                when (query.textField("kind")) {
                    "agents" -> agents
                    "notifications" -> json("""{"notifications":$notices,"unread":0,"total":0,"update":null}""")
                    else -> null
                }
            }
        }
        var now = 1_000_000L
        val center = AgentCenter { now }
        val client = desktop.client()
        center.poll(client)
        val shop = Folder("/home/me/shop", "shop", true)
        center.edit { it.copy(text = "Add search", project = NewAgentForm.PICKED, picked = shop, helper = "codex", ownCopy = true) }
        assertEquals("Add search", center.drafts.value.form.text)
        // Start: the form is empty again and what was sent waits.
        val sent = center.drafts.value.form
        center.started(PendingStart(sent, center.state.value.board!!.agents.map { it.id }, startMark(center.state.value.inbox), now))
        assertEquals(NewAgentForm(), center.drafts.value.form)
        assertEquals(1, center.drafts.value.starts.size)
        // The computer could not make the copy, while the person is on another page.
        notices = """[{"key":"agent-start","kind":"agent","priority":"high","title":"Add search couldn’t start","body":"This folder has nothing saved to copy yet.","at_ms":5,"read":false,"count":1,"action":null}]"""
        now += AgentCenter.GLANCE_MS
        center.poll(client)
        val failure = center.drafts.value.failed.single()
        assertEquals("Add search couldn’t start", failure.title)
        // Try again brings back the words, the folder, the helper and the switch, under the reason.
        center.tryAgain(failure)
        assertEquals(sent.copy(refused = "This folder has nothing saved to copy yet."), center.drafts.value.form)
        assertEquals(emptyList<FailedStart>(), center.drafts.value.failed)
        // A half-written message, and the line a sent one leaves.
        val search = center.state.value.board!!.agents.single { it.id == "search" }
        center.message(search.id, "also add")
        assertEquals("also add", center.drafts.value.messages[search.id])
        center.sent(search, "also add tests")
        assertNull(center.drafts.value.messages[search.id])
        now += AgentCenter.GLANCE_MS
        center.poll(client)
        assertEquals("Sent: “also add tests”. It reads this when its current step ends.", center.drafts.value.sent[search.id]?.note)
        // Another computer starts with nothing.
        center.reset()
        assertEquals(AgentDrafts(), center.drafts.value)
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
        assertEquals(8, center.state.value.board!!.agents.size)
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
        assertEquals(8, center.state.value.board!!.agents.size)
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
