package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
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
        for (offers in listOf(::hasProject, ::offersFiles, ::offersReview, ::offersMore)) {
            assertTrue(offers(git, SESSION))
            assertFalse("Without a session there is nothing to come back to", offers(git, null))
            assertTrue(offers(desktop(page = inSession()).screen(), null))
        }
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
        assertNotNull(codeScreen((still as Outcome.Ok).value)?.gitMap)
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
        val desktop = desktop().apply { onAgent = { "That session is gone." } }
        val shown = showCodeConversation(desktop.client())
        assertTrue(shown is Outcome.Failed)
        assertEquals(1, desktop.asked())
        assertTrue(desktop.delivered.isEmpty())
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
        val card = AgentCard(
            id = SESSION, title = "Opening hours", project = "Shop", branch = null, helper = "sovra", ownCopy = false, state = AgentState.Quiet, label = "Quiet",
            sinceMs = 1, doing = "", steps = 0, plan = null, filesChanged = 0, sharedFiles = 0, lastWords = "", asks = emptyList(), projectFolder = "/shop",
        )
        val shop = AgentProject("/shop", "Shop", busy = false)
        val garden = AgentProject("/garden", "Garden", busy = false)
        val board = AgentBoard(listOf(card), 1, 0, 0, listOf(shop, garden), emptyList(), loading = false, gitAvailable = true)
        fun page(board: AgentBoard?, session: String? = SESSION, project: String? = "Shop", tooOld: Boolean = false) = codeGitPage(board, tooOld, session, project)

        assertEquals(CodeGitPage.Own("/shop"), page(board))
        // The Git page there does not name the project. The session does.
        assertEquals(CodeGitPage.Own("/shop"), page(board, project = null))
        assertEquals(CodeGitPage.Own("/garden"), page(board, session = null, project = "Garden"))
        assertEquals(CodeGitPage.NotKnown, page(null))
        assertEquals(CodeGitPage.NotKnown, page(board.copy(agents = emptyList(), projects = emptyList(), loading = true)))
        assertEquals(CodeGitPage.Mirror, page(null, tooOld = true))
        assertEquals(CodeGitPage.Mirror, page(board.copy(gitAvailable = false)))
        assertEquals("Its folder is not among the projects that can be asked about", CodeGitPage.Mirror, page(board.copy(projects = listOf(garden))))
        assertEquals("Two of one name", CodeGitPage.Mirror, page(board.copy(projects = listOf(shop, shop.copy(folder = "/old/shop"))), session = null))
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
