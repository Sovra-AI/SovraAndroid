package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SESSION = "session-7"

private fun at(target: String, label: String?, role: String?, x: Double, y: Double, width: Double, height: Double) =
    UiElement(target, label, role, true, null, null, null, null, Bounds(x, y, width, height))

private val root = at("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0)

/** The open session as a current computer shows it, with the ways to the parts of its project. */
private fun inSession() = listOf(
    root,
    at("project", "Project Shop. Copy its folder path", "Button", 60.0, 10.0, 120.0, 30.0),
    at("agents", "Sessions", "Button", 190.0, 10.0, 80.0, 30.0),
    at("git-btn", "Git", "Button", 280.0, 10.0, 60.0, 30.0),
    at("files-btn", "Files", "Button", 350.0, 10.0, 60.0, 30.0),
    at("review-btn", REVIEW_BAR_LABEL, "Button", 420.0, 10.0, 120.0, 30.0),
    at("more-btn", "More: AI model, saving, name", "Button", 550.0, 10.0, 60.0, 30.0),
    at("log", CODE_CONVERSATION, "Log", 0.0, 50.0, 1200.0, 600.0),
)

/** Its Git page: none of those ways, and no name of the project. */
private fun onGit() = listOf(
    root,
    at("agents", "Sessions", "Button", 190.0, 10.0, 80.0, 30.0),
    at("git-btn", "Git", "Button", 280.0, 10.0, 60.0, 30.0),
    at("git", GIT_MAP_GROUP, "ScrollView", 0.0, 50.0, 1200.0, 750.0),
)

private fun onSessions() = listOf(root, at("agents", "Sessions", "Button", 190.0, 10.0, 80.0, 30.0), at("all", "All sessions", "Group", 0.0, 50.0, 1200.0, 750.0))

/** Opens the session when it is asked for it, and shows a part when its button is pressed. */
private fun desktop(session: String? = SESSION, page: List<UiElement> = onGit()) = FakeDesktop().apply {
    elements += page
    codeSession = session
    fun show(next: List<UiElement>) {
        elements.clear()
        elements += next
    }
    onAgent = {
        show(inSession())
        null
    }
    onDeliver = { input ->
        when (input.target) {
            "files-btn" -> elements += at("files", "Files", "Group", 800.0, 50.0, 400.0, 600.0)
            "review-btn" -> elements += at("review", REVIEW_CHANGES, "Group", 800.0, 50.0, 400.0, 600.0)
            "more-btn" -> if (!elements.removeAll { it.target == "more" }) elements += at("more", "More for this project", "Group", 0.0, 50.0, 1200.0, 200.0)
            // As on a current computer: it shows every session, and does not lead back.
            "agents" -> show(onSessions())
        }
    }
}

private val SHOP = AgentProject("/shop", "Shop", busy = false)
private val GARDEN = AgentProject("/garden", "Garden", busy = false)
private val board = AgentBoard(
    listOf(
        AgentCard(
            id = SESSION, title = "Opening hours", project = "Shop", branch = null, helper = "sovra", ownCopy = false, state = AgentState.Quiet, label = "Quiet",
            sinceMs = 1, doing = "", steps = 0, plan = null, filesChanged = 0, sharedFiles = 0, lastWords = "", asks = emptyList(), projectFolder = "/shop",
        ),
    ),
    1, 0, 0, listOf(SHOP, GARDEN), emptyList(), loading = false, gitAvailable = true,
)

private fun FakeDesktop.screen() = checkNotNull(codeScreen(snapshot()))
private fun FakeDesktop.asked() = requests.count { it == "agent" }

class CodeWaysTest {
    @Test
    fun aPageOfItsOwnIsLeftByAskingForTheSessionThatIsOpen() {
        for (page in listOf(onGit(), onSessions())) {
            val screen = checkNotNull(desktop(page = page).screen())
            assertTrue(screen.elsewhere)
            assertEquals(CodeWay.Open(SESSION), wayToConversation(screen, SESSION))
            // Without a session, or after it was asked for: the button, as before.
            assertEquals("agents", (wayToConversation(screen, null) as CodeWay.Press).button.target)
        }
        val there = checkNotNull(desktop(page = inSession()).screen())
        assertFalse(there.elsewhere)
        assertEquals(CodeWay.Here, wayToConversation(there, SESSION))
    }

    @Test
    fun theProjectAndItsPartsStayWhileItsGitHasThePage() {
        val git = desktop().screen()
        assertNull(git.bar.project)
        val there = desktop(page = inSession()).screen()
        assertTrue(hasProject(git) && hasProject(there))
        for (offers in listOf(::offersFiles, ::offersReview, ::offersMore)) {
            assertTrue(offers(git, SESSION))
            assertFalse("Without a session there is nothing to come back to", offers(git, null))
            assertTrue(offers(there, null))
        }
        // The list of sessions can be the one of another project.
        assertFalse(hasProject(desktop(page = onSessions()).screen()))
    }

    @Test
    fun saysWhichProjectIsOpenAlsoWhereTheBarDoesNot() {
        val shop = CodeOpenProject("Shop", "/shop")
        assertEquals(shop, codeOpenProject(desktop(page = inSession()).screen(), board, SESSION))
        assertEquals(shop, codeOpenProject(desktop().screen(), board, SESSION))
        assertNull("All sessions are of no project", codeOpenProject(desktop(page = onSessions()).screen(), board, SESSION))
        assertNull(codeOpenProject(desktop().screen(), board, null))
        // The Git page of a current computer has the name of its project in its heading.
        val heading = at("heading", "Git · Garden", "Heading", 20.0, 60.0, 300.0, 24.0)
        assertEquals(CodeOpenProject("Garden", "/garden"), codeOpenProject(desktop(page = onGit() + heading).screen(), board, null))
        // Two of one name: the name is known and the folder is not.
        assertEquals(CodeOpenProject("Shop"), codeOpenProject(desktop(page = inSession()).screen(), board.copy(projects = listOf(SHOP, SHOP.copy(folder = "/old/shop"))), null))
    }

    @Test
    fun saysWhatTheComputerShowsInstead() {
        val git = desktop().screen()
        assertEquals("Your computer is showing Git history.", codeElsewhere(git, wayToConversation(git, SESSION)))
        assertEquals(
            "Your computer is showing Git history. It doesn’t say which session is open, so your sessions come up there first.",
            codeElsewhere(git, wayToConversation(git, null)),
        )
        val all = desktop(page = onSessions()).screen()
        assertEquals("Your computer is showing your sessions.", codeElsewhere(all, wayToConversation(all, null)))
    }

    @Test
    fun comesBackFromGitByOpeningTheSessionOnce() = runTest {
        val desktop = desktop()
        val shown = showCodeConversation(desktop.client())
        assertNotNull(codeScreen((shown as Outcome.Ok).value)?.conversation)
        assertEquals(1, desktop.asked())
        assertTrue("Nothing is pressed there", desktop.delivered.isEmpty())
    }

    @Test
    fun aLostAnswerIsLookedAtAndNeverAskedForAgain() = runTest {
        val desktop = desktop().apply { dropReplyFor = "agent" }
        val shown = showCodeConversation(desktop.client())
        assertNotNull(codeScreen((shown as Outcome.Ok).value)?.conversation)
        assertEquals(1, desktop.asked())

        // It did not open there either: that is said, and nothing is sent again.
        val stuck = desktop().apply {
            onAgent = { null }
            dropReplyFor = "agent"
        }
        val still = showCodeConversation(stuck.client())
        assertEquals("The conversation did not come back on your computer. Choose it from Sessions.", (still as Outcome.Failed).message)
        assertEquals(1, stuck.asked())
        assertTrue(stuck.delivered.isEmpty())
    }

    @Test
    fun waitsUntilTheSessionIsThere() = runTest {
        var looks = 0
        val desktop = desktop().apply {
            onAgent = { null }
            onInspect = {
                looks += 1
                if (asked() == 1 && looks == 4) {
                    elements.clear()
                    elements += inSession()
                }
            }
        }
        val shown = showCodeConversation(desktop.client())
        assertNotNull(codeScreen((shown as Outcome.Ok).value)?.conversation)
        assertEquals(1, desktop.asked())
    }

    @Test
    fun aRefusalIsSaidAndNothingElseIsTried() = runTest {
        for (refusal in listOf("stale_observation", "invalid_request")) {
            val desktop = desktop().apply {
                onAgent = { "That session is gone." }
                agentRefusal = refusal
                // It tells of its sessions, so it is not one that does not know the question.
                records = mapOf("agents" to Json.parseToJsonElement("""{"agents":[],"total":0,"needs_you":0,"working":0}"""))
            }
            val shown = showCodeConversation(desktop.client())
            assertEquals("That session is gone.", (shown as Outcome.Failed).message)
            assertEquals(1, desktop.asked())
            assertTrue(desktop.delivered.isEmpty())
        }
    }

    @Test
    fun pressesSessionsWithoutASessionOrOnAComputerThatCannotBeAsked() = runTest {
        for (computer in listOf(desktop(session = null), desktop().apply { onAgent = null })) {
            computer.onDeliver = { input ->
                if (input.target == "agents") {
                    computer.elements.clear()
                    computer.elements += inSession()
                }
            }
            val shown = showCodeConversation(computer.client())
            assertNotNull(codeScreen((shown as Outcome.Ok).value)?.conversation)
            assertEquals(listOf(Input("click", "agents")), computer.delivered)
        }
    }

    @Test
    fun aComputerThatOnlyComesToItsSessionsSaysSoForAPart() = runTest {
        val desktop = desktop(session = null)
        val files = showCodeFiles(desktop.client())
        assertEquals("Your computer is showing your sessions. Choose one first.", (files as Outcome.Failed).message)
        assertEquals(listOf(Input("click", "agents")), desktop.delivered)
    }

    /** A current computer goes on saying that the session is open which was open before. */
    @Test
    fun theProjectThatWasChosenStaysOnTheComputer() = runTest {
        for (beside in listOf(true, false)) {
            // Beside the conversation, or over it in a narrow window.
            val list = at("list", "Projects", "List", 0.0, 50.0, 260.0, 700.0)
            val garden = at("garden", "Show project Garden, 1 needs you, 3 saved", "Button", 10.0, 130.0, 190.0, 40.0)
            val desktop = desktop(page = (if (beside) inSession() else inSession().filter { it.target != "log" }) + list + garden)
            val pressed = desktop.onDeliver
            desktop.onDeliver = { input ->
                if (input.target == "garden") {
                    desktop.elements.clear()
                    desktop.elements += onSessions()
                } else pressed?.invoke(input)
            }
            val client = desktop.client()
            assertTrue(openCodeProject(client, "Garden", "garden") is Outcome.Ok)
            assertEquals(SESSION, desktop.codeSession)
            assertNotNull(desktop.screen().overview)
            // Nor by a later look.
            assertNotNull(codeScreen((showCodeConversation(client, stays = true) as Outcome.Ok).value)?.overview)
            assertEquals("The old session is of another project", 0, desktop.asked())
            assertEquals(listOf(Input("click", "garden")), desktop.delivered)

            // The person asks for it.
            assertNotNull(codeScreen((showCodeConversation(client) as Outcome.Ok).value)?.conversation)
            assertEquals(1, desktop.asked())
        }
    }

    @Test
    fun aProjectIsOnlyChosenWhereItWasSeen() = runTest {
        val list = at("list", "Projects", "List", 0.0, 50.0, 260.0, 700.0)
        val twins = listOf(at("one", "Resume Shop", "Button", 10.0, 130.0, 190.0, 40.0), at("two", "Resume Shop", "Button", 10.0, 180.0, 190.0, 40.0))
        val desktop = desktop(page = inSession() + list + twins)
        val client = desktop.client()
        assertEquals("Several sessions have that name. Choose one from Sessions.", (openCodeProject(client, "Shop") as Outcome.Failed).message)
        assertTrue(openCodeProject(client, "Shop", "three") is Outcome.Failed)
        assertTrue(desktop.delivered.isEmpty())
        assertTrue(openCodeProject(client, "Shop", "two") is Outcome.Ok)
        assertEquals(listOf(Input("click", "two")), desktop.delivered)
    }

    @Test
    fun whatCoversTheConversationClosesAndItsOwnPagesStay() = runTest {
        val covered = inSession().filter { it.target != "log" } +
            at("list", "Projects", "List", 0.0, 50.0, 1200.0, 700.0) + at("close", "Close", "Button", 1100.0, 60.0, 30.0, 30.0)
        val desktop = desktop(page = covered)
        desktop.onDeliver = {
            desktop.elements.clear()
            desktop.elements += inSession()
        }
        assertNotNull(codeScreen((showCodeConversation(desktop.client(), stays = true) as Outcome.Ok).value)?.conversation)
        assertEquals(listOf(Input("click", "close")), desktop.delivered)
        assertEquals(0, desktop.asked())

        val git = desktop()
        assertNotNull(codeScreen((showCodeConversation(git.client(), stays = true) as Outcome.Ok).value)?.gitMap)
        assertTrue(git.asked() == 0 && git.delivered.isEmpty())
    }

    @Test
    fun everyFolderStandsOnceInTheListOfProjects() {
        fun projects(vararg rows: UiElement, more: List<UiElement> = emptyList()) =
            checkNotNull(desktop(page = listOf(root, at("list", "Projects", "List", 0.0, 50.0, 260.0, 700.0)) + rows + more).screen().projects)
        fun row(target: String, label: String, y: Double, chosen: Boolean? = null) =
            at(target, label, "Button", 10.0, y, 190.0, 40.0).copy(checked = chosen)

        // Its own list has them all, with what waits and what is saved.
        val named = codeProjectLines(
            projects(row("s", "Project Shop, showing, 1 finished", 80.0), row("g", "Show project Garden, 2 need you, 3 saved", 130.0), row("h", "Show project Home, new, 1 saved", 180.0)), board, "",
        )
        assertEquals(listOf("Shop", "Garden", "Home, new"), named.map { it.name })
        assertEquals(listOf("/shop", "/garden", null), named.map { it.listed?.folder })
        assertEquals(listOf(false, true, false), named.map { it.entry!!.needsYou })
        assertEquals(listOf("Garden"), codeProjectLines(projects(row("s", "Show project Shop", 80.0), row("g", "Show project Garden", 130.0)), board, "gard").map { it.name })

        // Two of one name are told apart by their folder, and without it they are not guessed.
        val twins = board.copy(projects = listOf(SHOP, SHOP.copy(folder = "/old/shop")))
        val told = codeProjectLines(projects(row("a", "Show project Shop in /old/shop", 80.0), row("b", "Show project Shop", 130.0)), twins, "")
        assertEquals(listOf("/old/shop", null), told.map { it.listed?.folder })

        // An older list holds sessions to go on with: the folders that are known come before them.
        val older = projects(row("r", "Resume Garden", 80.0), row("t", "Resume Fix the menu", 130.0))
        assertEquals(listOf("Shop" to null, "Garden" to "r", "Fix the menu" to "t"), codeProjectLines(older, board, "").map { it.name to it.element?.target })
        assertEquals(listOf("/shop", "/garden", null), codeProjectLines(older, board, "").map { it.listed?.folder })
        assertEquals(listOf("r", "t"), codeProjectLines(older, null, "").map { it.key })
        val archived = projects(row("x", "Restore Garden", 130.0), more = listOf(row("recent", "Recent", 60.0, false), row("old", "Archived", 60.0, true)))
        assertEquals(listOf(CodeProjectLine(session = archived.rows.single())), codeProjectLines(archived, board, ""))
    }

    @Test
    fun reviewChangesIsClosedOnceWhereItIsOpen() = runTest {
        val desktop = desktop(page = inSession() + at("review", REVIEW_CHANGES, "Group", 800.0, 50.0, 400.0, 600.0) + at("shut", REVIEW_CLOSE, "Button", 1150.0, 60.0, 30.0, 30.0))
        val close = checkNotNull(desktop.screen().review?.close)
        desktop.onDeliver = { input -> desktop.elements.removeAll { it.target == "review" || it.target == input.target } }
        assertTrue(closeCodeReview(desktop.client()) is Outcome.Ok)
        assertTrue(closeCodeReview(desktop.client()) is Outcome.Ok)
        assertEquals(listOf(Input("click", close.target)), desktop.delivered)
    }

    @Test
    fun everyPartComesBackToTheSessionFirst() = runTest {
        val ways = listOf<Pair<String, suspend (RemoteClient) -> Outcome<InspectResult>>>(
            "files-btn" to ::showCodeFiles, "review-btn" to ::openCodeReview, "more-btn" to ::openCodeMore,
        )
        for ((button, open) in ways) {
            val desktop = desktop()
            val shown = checkNotNull(codeScreen((open(desktop.client()) as Outcome.Ok).value))
            assertTrue(button, shown.files != null || shown.review != null || shown.more != null)
            assertEquals(1, desktop.asked())
            assertEquals(listOf(Input("click", button)), desktop.delivered)
        }
    }

    @Test
    fun gitIsTheAppsOwnPageWhereverTheComputerOffersIt() {
        fun page(board: AgentBoard?, project: CodeOpenProject? = CodeOpenProject("Shop", "/shop"), tooOld: Boolean = false) = codeGitPage(board, tooOld, project)

        assertEquals(CodeGitPage.Own("/shop"), page(board))
        assertEquals(CodeGitPage.NotKnown, page(null))
        assertEquals(CodeGitPage.NotKnown, page(board.copy(agents = emptyList(), projects = emptyList(), loading = true)))
        assertEquals(CodeGitPage.Mirror, page(null, tooOld = true))
        assertEquals(CodeGitPage.Mirror, page(board.copy(gitAvailable = false)))
        // It does not say which project is open, so the person does. Nothing is pressed there for it.
        assertEquals(CodeGitPage.Choose(listOf(SHOP, GARDEN)), page(board, project = null))
        assertEquals(CodeGitPage.Choose(listOf(SHOP, GARDEN)), page(board, project = CodeOpenProject("Shop")))
        assertEquals("Its folder is not among the projects that can be asked about", CodeGitPage.Choose(listOf(GARDEN)), page(board.copy(projects = listOf(GARDEN))))
    }

    @Test
    fun comparingWithNothingClearsWhatWasComparedBefore() = runTest {
        val review = listOf(
            root, at("rev", REVIEW_CHANGES, "Group", 100.0, 60.0, 900.0, 700.0),
            at("base", REVIEW_BASE_LABEL, "TextInput", 120.0, 80.0, 300.0, 30.0), at("cmp", REVIEW_COMPARE, "Button", 430.0, 80.0, 80.0, 30.0),
        )
        val clears = listOf(Input("click", "base"), Input("key", key = "secondary-a"), Input("key", key = "backspace"))
        val desktop = desktop(page = review)
        val shown = checkNotNull(desktop.screen().review)
        val box = checkNotNull(shown.compareInput).ref()
        val compare = shown.compareButton?.ref()
        assertTrue(compareInReview(desktop.client(), box, compare, " ") is Outcome.Ok)
        assertEquals(clears + Input("click", "cmp"), desktop.delivered)

        desktop.delivered.clear()
        assertTrue(compareInReview(desktop.client(), box, compare, "main") is Outcome.Ok)
        assertEquals(clears + Input("type", text = "main") + Input("click", "cmp"), desktop.delivered)

        // What could not be written is not compared.
        val gone = desktop(page = review.filter { it.target != "base" })
        assertTrue(compareInReview(gone.client(), box, compare, "") is Outcome.Failed)
        assertTrue(gone.delivered.isEmpty())
    }

    @Test
    fun moreIsClosedWithWhatIsOpenInIt() = runTest {
        val desktop = desktop(page = inSession() + at("more", "More for this project", "Group", 0.0, 50.0, 1200.0, 200.0))
        assertTrue(closeCodeMore(desktop.client(), chooser = false, modes = false) is Outcome.Ok)
        assertEquals(listOf(Input("click", "more-btn")), desktop.delivered)
        // It is closed already: its button would open it again.
        assertTrue(closeCodeMore(desktop.client(), chooser = true, modes = false) is Outcome.Ok)
        assertEquals(1, desktop.delivered.size)
    }

    @Test
    fun choicesThatComeUpAfterTheyWereLeftAreClosed() = runTest {
        val mode = at("mode", "Ask first. Choose how much the helper asks before it acts", "Button", 20.0, 740.0, 120.0, 30.0)
        val choices = listOf(at("modes", "How much the helper may do", "RadioGroup", 20.0, 660.0, 300.0, 70.0), at("one", "Ask first. It asks before each step", "Button", 24.0, 664.0, 290.0, 30.0))
        var looks = 0
        val desktop = desktop(page = inSession() + at("box", CODE_BOX_LABEL, "MultilineTextInput", 20.0, 700.0, 900.0, 30.0) + mode)
        desktop.onInspect = { if (++looks == 2) desktop.elements += choices }
        assertTrue(closeCodeModes(desktop.client()) is Outcome.Ok)
        assertEquals(listOf(Input("click", "mode")), desktop.delivered)

        // They never came: nothing is pressed.
        val none = desktop(page = inSession() + at("box", CODE_BOX_LABEL, "MultilineTextInput", 20.0, 700.0, 900.0, 30.0) + mode)
        assertTrue(closeCodeModes(none.client()) is Outcome.Ok)
        assertTrue(none.delivered.isEmpty())
    }
}
