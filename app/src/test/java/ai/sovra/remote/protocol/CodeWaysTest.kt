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

/** What has the page on the computer. The list of projects stands beside it, or covers it in a small window. */
private enum class Page { Session, Start, Git, Sessions, NewSession }

/**
 * A current computer, as Sovra's own window behaves (`code_view.rs`): Git and the sessions are
 * pages of their own. To open a session there does not turn the page. `Start something new` shows
 * the Start page, and pressed on that page it goes back to the open session and drops the request
 * that waited. In a small window the list closes with every press.
 */
private class Desktop(var page: Page = Page.Git, val small: Boolean = false, session: String? = SESSION, var request: String? = null, var listOpen: Boolean = false) {
    val fake = FakeDesktop()
    /** The session belongs to the project that the page is about. */
    var ofProject = true
    /** The buttons that do nothing when they are pressed. */
    var dead = emptySet<String>()
    /** An older list of projects, without the button. */
    var older = false
    /** After a press the page stays as it was for this many looks. */
    var slow = 0
    private var due = 0
    private val open = mutableSetOf<String>()

    init {
        fake.codeSession = session
        fake.records = mapOf("agents" to Json.parseToJsonElement("""{"agents":[],"total":0,"needs_you":0,"working":0}"""))
        // It takes the session, and the page stays.
        fake.onAgent = { null }
        fake.onDeliver = { input -> if (input.target != null && input.target !in dead) press(input.target) }
        fake.onInspect = { if (due > 0 && --due == 0) draw() }
        draw()
    }

    private fun press(target: String) {
        when (target) {
            "projects" -> listOpen = !listOpen
            "new" -> {
                if (page == Page.Start) request = null
                page = if (page != Page.Start) Page.Start else if (ofProject) Page.Session else Page.Sessions
                if (small) listOpen = false
            }
            "garden" -> {
                ofProject = false
                page = Page.Sessions
                if (small) listOpen = false
            }
            // As there: every session first, and from there back to the open one.
            "agents" -> page = if (page == Page.Sessions && ofProject && older) Page.Session else Page.Sessions
            "git-btn" -> page = Page.Git
            "files-btn", "review-btn", "more-btn" -> if (!open.remove(target)) open += target
        }
        if (slow > 0) due = slow else draw()
    }

    private fun draw() {
        val left = if (listOpen && !small) 260.0 else 0.0
        fun group(target: String, label: String, role: String = "Group") = at(target, label, role, left, 50.0, 1200.0 - left, 700.0)
        val inSession = page == Page.Session
        val covered = listOpen && small
        fake.elements.clear()
        fake.elements += listOf(root, at("projects", "Projects", "Button", 10.0, 10.0, 40.0, 30.0), at("agents", "Sessions", "Button", 190.0, 10.0, 80.0, 30.0), at("git-btn", "Git", "Button", 280.0, 10.0, 60.0, 30.0))
        if (inSession) fake.elements += listOf(
            at("project", "Project Shop. Copy its folder path", "Button", 60.0, 10.0, 120.0, 30.0),
            at("files-btn", "Files", "Button", 350.0, 10.0, 60.0, 30.0),
            at("review-btn", REVIEW_BAR_LABEL, "Button", 420.0, 10.0, 120.0, 30.0),
            at("more-btn", "More: AI model, saving, name", "Button", 550.0, 10.0, 60.0, 30.0),
        )
        if (!covered) fake.elements += when (page) {
            Page.Session -> listOf(at("log", CODE_CONVERSATION, "Log", left, 50.0, 1200.0 - left, 600.0))
            Page.Start -> listOfNotNull(
                group("start", CODE_START), at("title", "What do you want to build?", "Heading", left + 20, 60.0, 400.0, 24.0),
                at("folder", CODE_FOLDER_LABEL, "TextInput", left + 20, 200.0, 300.0, 30.0),
                request?.let { at("request", "The helper starts on this as soon as you choose: “$it”", "Note", left + 20, 100.0, 400.0, 20.0) },
            )
            Page.Git -> listOf(group("git", GIT_MAP_GROUP, "ScrollView"))
            Page.Sessions -> listOf(group("all", "All sessions"))
            Page.NewSession -> listOf(group("fresh", "New session"))
        }
        if (listOpen) {
            fake.elements += listOf(at("list", "Projects", "List", 0.0, 50.0, if (small) 1200.0 else 260.0, 700.0), at("garden", "Show project Garden, 1 needs you, 3 saved", "Button", 10.0, 130.0, 190.0, 40.0))
            if (!older) fake.elements += at("new", "Start something new", "Button", 10.0, 80.0, 190.0, 30.0)
        }
        if (inSession && "files-btn" in open) fake.elements += at("files", "Files", "Group", 800.0, 50.0, 400.0, 600.0)
        if (inSession && "review-btn" in open) fake.elements += at("review", REVIEW_CHANGES, "Group", 800.0, 50.0, 400.0, 600.0)
        if (inSession && "more-btn" in open) fake.elements += at("more", "More for this project", "Group", 0.0, 50.0, 1200.0, 200.0)
    }

    fun client() = fake.client()
    fun screen() = checkNotNull(codeScreen(fake.snapshot()))
    val pressed get() = fake.delivered.map { it.target }
    /** How often it was asked for something that does not turn the page. */
    val asked get() = fake.requests.count { it == "agent" }
}

/** What a computer shows that changes nothing by itself. */
private fun showing(page: List<UiElement>) = FakeDesktop().apply {
    elements += page
    codeSession = SESSION
}

private fun inSession() = Desktop(Page.Session).fake.elements.toList()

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
private val Outcome<InspectResult>.screen get() = checkNotNull(codeScreen((this as Outcome.Ok).value))
private val Outcome<*>.said get() = (this as Outcome.Failed).message

class CodeWaysTest {
    @Test
    fun decidesEachStepBackFromWhatTheComputerShows() {
        fun next(way: CodeWayBack, desktop: Desktop, session: String? = SESSION) = when (val next = way.next(desktop.screen(), session)) {
            is CodeWay.Press -> next.button.target
            else -> next
        }
        for (page in listOf(Page.Git, Page.Sessions, Page.NewSession)) for (small in listOf(true, false)) {
            assertTrue(Desktop(page).screen().elsewhere)
            val way = CodeWayBack()
            assertEquals("projects", next(way, Desktop(page, small)))
            assertEquals("new", next(way, Desktop(page, small, listOpen = true)))
            // On the Start page the same button again. In a small window the list closed meanwhile.
            assertEquals(if (small) "projects" else "new", next(way, Desktop(Page.Start, small, listOpen = !small)))
            assertEquals("new", next(way, Desktop(Page.Start, small, listOpen = true)))
            assertEquals(CodeWay.Here, next(way, Desktop(Page.Session, small)))
        }
        // The Start page is only left when this way opened it, a session is open, and nothing waits there.
        assertEquals(CodeWay.Here, next(CodeWayBack(), Desktop(Page.Start, listOpen = true)))
        val opened = CodeWayBack().also { next(it, Desktop(listOpen = true)) }
        assertEquals(CodeWay.Here, next(opened, Desktop(Page.Start, listOpen = true), session = null))
        assertEquals(CodeWay.Here, next(opened, Desktop(Page.Start, listOpen = true, request = "A shop")))
        // It came to the sessions again, as the open one is of another project: no second round.
        next(opened, Desktop(Page.Start, listOpen = true))
        assertEquals(CodeWay.None, next(opened, Desktop(Page.Sessions, listOpen = true)))
    }

    @Test
    fun theProjectAndItsPartsStayWhileItsGitHasThePage() {
        val git = Desktop().screen()
        assertNull(git.bar.project)
        val there = Desktop(Page.Session).screen()
        assertTrue(hasProject(git) && hasProject(there))
        for (offers in listOf(::offersFiles, ::offersReview, ::offersMore)) {
            assertTrue(offers(git, SESSION))
            assertFalse("Without a session there is nothing to come back to", offers(git, null))
            assertTrue(offers(there, null))
        }
        // The list of sessions can be the one of another project.
        assertFalse(hasProject(Desktop(Page.Sessions).screen()))
    }

    @Test
    fun saysWhichProjectIsOpenAlsoWhereTheBarDoesNot() {
        val shop = CodeOpenProject("Shop", "/shop")
        val there = Desktop(Page.Session)
        assertEquals(shop, codeOpenProject(there.screen(), board, SESSION))
        assertEquals(shop, codeOpenProject(Desktop().screen(), board, SESSION))
        assertNull("All sessions are of no project", codeOpenProject(Desktop(Page.Sessions).screen(), board, SESSION))
        assertNull(codeOpenProject(Desktop().screen(), board, null))
        // The Git page of a current computer has the name of its project in its heading.
        val heading = at("heading", "Git · Garden", "Heading", 20.0, 60.0, 300.0, 24.0)
        val garden = showing(Desktop().fake.elements + heading).screen()
        assertEquals(CodeOpenProject("Garden", "/garden"), codeOpenProject(garden, board, null))
        // It can be another project's: then the open one has its own name and its own folder here.
        assertEquals(shop, codeOpenProject(garden, board, SESSION))
        // Two of one name: the name is known and the folder is not.
        assertEquals(CodeOpenProject("Shop"), codeOpenProject(there.screen(), board.copy(agents = emptyList(), projects = listOf(SHOP, SHOP.copy(folder = "/old/shop"))), null))
    }

    @Test
    fun saysWhatTheComputerShowsInstead() {
        assertEquals("Your computer is showing Git history.", codeElsewhere(Desktop().screen()))
        assertEquals("Your computer is showing your sessions.", codeElsewhere(Desktop(Page.Sessions).screen()))
        assertEquals("Your computer is showing the page for a new session.", codeElsewhere(Desktop(Page.NewSession).screen()))
        assertEquals("Your computer is showing your projects.", codeElsewhere(Desktop(small = true, listOpen = true).screen()))
    }

    @Test
    fun knowsThePageThatOnlyThePersonThereCanLeave() {
        assertTrue(keepsPrivate("Leave the private session, terminal or approval view on the computer before using this window from your phone."))
        assertFalse(keepsPrivate("Your computer is not reachable right now."))
        assertFalse(keepsPrivate(null))
    }

    @Test
    fun comesBackFromEveryPageInEveryWindow() = runTest {
        for (page in listOf(Page.Git, Page.Sessions, Page.NewSession)) {
            val wide = Desktop(page)
            assertNotNull(showCodeConversation(wide.client()).screen.conversation)
            assertEquals(listOf("projects", "new", "new"), wide.pressed)

            val small = Desktop(page, small = true)
            assertNotNull(showCodeConversation(small.client()).screen.conversation)
            assertEquals(listOf("projects", "new", "projects", "new"), small.pressed)

            // The list stands there already, or covers that page, so that it is not known yet what is behind it.
            val beside = Desktop(page, listOpen = true)
            assertNotNull(showCodeConversation(beside.client()).screen.conversation)
            assertEquals(listOf("new", "new"), beside.pressed)
            val behind = Desktop(page, small = true, listOpen = true)
            assertNotNull(showCodeConversation(behind.client()).screen.conversation)
            assertEquals(listOf("projects", "projects", "new", "projects", "new"), behind.pressed)
            // To open the session would not turn the page, so it is not asked for.
            assertTrue(listOf(wide, small, beside, behind).all { it.asked == 0 })
        }
    }

    @Test
    fun aLostAnswerIsLookedAtBeforeAnythingElse() = runTest {
        for (small in listOf(true, false)) {
            val desktop = Desktop(small = small)
            var lose = true
            val press = desktop.fake.onDeliver
            desktop.fake.onDeliver = { input ->
                press?.invoke(input)
                // The press worked, and its answer does not arrive.
                if (input.target == "new" && lose) {
                    lose = false
                    desktop.fake.dropReplyFor = "click"
                }
            }
            assertNotNull(showCodeConversation(desktop.client()).screen.conversation)
            assertEquals(if (small) listOf("projects", "new", "projects", "new") else listOf("projects", "new", "new"), desktop.pressed)
        }
    }

    @Test
    fun waitsForThePageToTurnBeforeTheNextStep() = runTest {
        val desktop = Desktop(small = true).apply { slow = 4 }
        assertNotNull(showCodeConversation(desktop.client()).screen.conversation)
        assertEquals(listOf("projects", "new", "projects", "new"), desktop.pressed)
    }

    @Test
    fun endsOnTheStartPageWithoutASessionOrWithARequestThere() = runTest {
        for (small in listOf(true, false)) {
            val none = Desktop(session = null, small = small)
            assertNotNull(showCodeConversation(none.client()).screen.start)
            assertEquals(listOf("projects", "new"), none.pressed)

            val waits = Desktop(small = small, request = "A shop for bulbs")
            assertEquals("A shop for bulbs", showCodeConversation(waits.client()).screen.start?.request)
            assertEquals(listOf("projects", "new"), waits.pressed)
            assertEquals("A shop for bulbs", waits.request)

            // The Start page that somebody opened there stays.
            val start = Desktop(Page.Start, small = small)
            assertNotNull(showCodeConversation(start.client()).screen.start)
            assertTrue(start.pressed.isEmpty())
        }
    }

    @Test
    fun saysThatItDidNotComeAndDoesNotGoRoundInCircles() = runTest {
        // Nothing happens there: one press, and no more.
        val stuck = Desktop().apply { dead = setOf("projects") }
        assertEquals(NOT_BACK, showCodeConversation(stuck.client()).said)
        assertEquals(listOf("projects"), stuck.pressed)

        // The open session is of another project than the page: the button comes to the sessions again.
        for (small in listOf(true, false)) {
            val other = Desktop(Page.Sessions, small = small).apply { ofProject = false }
            assertEquals(NOT_BACK, showCodeConversation(other.client()).said)
            assertTrue("${other.pressed}", other.pressed.size <= 6)
        }

        // Its answers are lost every time, and it does nothing.
        val deaf = Desktop().apply { dead = setOf("projects") }
        val client = deaf.client()
        deaf.fake.onInspect = { deaf.fake.dropReplyFor = "click" }
        val said = showCodeConversation(client)
        assertTrue("$said", said is Outcome.Failed)
        assertTrue("${deaf.pressed}", deaf.pressed.size <= 6)
    }

    @Test
    fun anOlderComputerGoesBackWithItsSessionsButton() = runTest {
        for ((page, presses) in listOf(Page.Sessions to 1, Page.Git to 2, Page.NewSession to 2)) {
            val desktop = Desktop(page, listOpen = true).apply { older = true }
            desktop.fake.elements.removeAll { it.target == "new" }
            assertNotNull(showCodeConversation(desktop.client()).screen.conversation)
            assertEquals(List(presses) { "agents" }, desktop.pressed)
        }
    }

    /** A current computer goes on saying that the session is open which was open before. */
    @Test
    fun theProjectThatWasChosenStaysOnTheComputer() = runTest {
        for (page in Page.entries) for (small in listOf(true, false)) {
            val desktop = Desktop(page, small = small, listOpen = true)
            val client = desktop.client()
            assertTrue(openCodeProject(client, "Garden", "garden") is Outcome.Ok)
            assertEquals(SESSION, desktop.fake.codeSession)
            assertNotNull(desktop.screen().overview)
            // Nor by a later look.
            assertNotNull(showCodeConversation(client, stays = true).screen.overview)
            assertEquals(listOf("garden"), desktop.pressed)
            assertEquals("The old session is of another project", 0, desktop.asked)
        }
    }

    @Test
    fun aProjectIsOnlyChosenWhereItWasSeen() = runTest {
        val list = at("list", "Projects", "List", 0.0, 50.0, 260.0, 700.0)
        val twins = listOf(at("one", "Resume Shop", "Button", 10.0, 130.0, 190.0, 40.0), at("two", "Resume Shop", "Button", 10.0, 180.0, 190.0, 40.0))
        val desktop = showing(inSession() + list + twins)
        val client = desktop.client()
        assertEquals("Several sessions have that name. Choose one from Sessions.", (openCodeProject(client, "Shop") as Outcome.Failed).message)
        assertTrue(openCodeProject(client, "Shop", "three") is Outcome.Failed)
        assertTrue(desktop.delivered.isEmpty())
        assertTrue(openCodeProject(client, "Shop", "two") is Outcome.Ok)
        assertEquals(listOf(Input("click", "two")), desktop.delivered)
    }

    @Test
    fun whatCoversTheConversationClosesAndItsOwnPagesStay() = runTest {
        val covered = Desktop(Page.Session, small = true, listOpen = true)
        assertNotNull(showCodeConversation(covered.client(), stays = true).screen.conversation)
        assertEquals(listOf("projects"), covered.pressed)
        val beside = Desktop(Page.Session, listOpen = true)
        assertNotNull(showCodeConversation(beside.client()).screen.conversation)
        assertTrue(beside.pressed.isEmpty())

        val git = Desktop()
        assertNotNull(showCodeConversation(git.client(), stays = true).screen.gitMap)
        assertTrue(git.pressed.isEmpty())
    }

    @Test
    fun aRequestStillWaitsWhileTheListCoversItsPage() = runTest {
        val open = Desktop(Page.Start, request = "A shop", small = true)
        val covered = Desktop(Page.Start, request = "A shop", small = true, listOpen = true)
        assertTrue(requestWaits(false, open.screen()))
        assertTrue(requestWaits(true, covered.screen()))
        assertFalse("Nothing is made up for a list that covers something else", requestWaits(false, covered.screen()))
        assertFalse(requestWaits(true, Desktop(Page.Session).screen()))
        assertFalse(requestWaits(true, Desktop(Page.Start).screen()))

        // A folder goes to that page, and what waits there stays: the list closes, and its own button is not pressed.
        assertTrue(openCodeFolder(covered.client(), "/new/shop") is Outcome.Ok)
        assertEquals("A shop", covered.request)
        assertFalse("${covered.pressed}", "new" in covered.pressed)
        assertTrue(covered.fake.delivered.contains(Input("type", text = "/new/shop")))
    }

    @Test
    fun everyFolderStandsOnceInTheListOfProjects() {
        fun projects(vararg rows: UiElement, more: List<UiElement> = emptyList()) =
            checkNotNull(showing(listOf(root, at("list", "Projects", "List", 0.0, 50.0, 260.0, 700.0)) + rows + more).screen().projects)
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
        val desktop = showing(inSession() + at("review", REVIEW_CHANGES, "Group", 800.0, 50.0, 400.0, 600.0) + at("shut", REVIEW_CLOSE, "Button", 1150.0, 60.0, 30.0, 30.0))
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
            for (small in listOf(true, false)) {
                val desktop = Desktop(small = small)
                val shown = open(desktop.client()).screen
                assertTrue(button, shown.files != null || shown.review != null || shown.more != null)
                assertEquals((if (small) listOf("projects", "new", "projects", "new") else listOf("projects", "new", "new")) + button, desktop.pressed)
            }
            // It says why, when the session does not come.
            val stuck = Desktop().apply { dead = setOf("projects") }
            assertEquals(NOT_BACK, open(stuck.client()).said)
            assertEquals(listOf("projects"), stuck.pressed)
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
        val desktop = showing(review)
        val shown = checkNotNull(desktop.screen().review)
        val box = checkNotNull(shown.compareInput).ref()
        val compare = shown.compareButton?.ref()
        assertTrue(compareInReview(desktop.client(), box, compare, " ") is Outcome.Ok)
        assertEquals(clears + Input("click", "cmp"), desktop.delivered)

        desktop.delivered.clear()
        assertTrue(compareInReview(desktop.client(), box, compare, "main") is Outcome.Ok)
        assertEquals(clears + Input("type", text = "main") + Input("click", "cmp"), desktop.delivered)

        // What could not be written is not compared.
        val gone = showing(review.filter { it.target != "base" })
        assertTrue(compareInReview(gone.client(), box, compare, "") is Outcome.Failed)
        assertTrue(gone.delivered.isEmpty())
    }

    @Test
    fun moreIsClosedWithWhatIsOpenInIt() = runTest {
        val desktop = Desktop(Page.Session).also { it.fake.onDeliver?.invoke(Input("click", "more-btn")) }.fake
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
        val desktop = showing(inSession() + at("box", CODE_BOX_LABEL, "MultilineTextInput", 20.0, 700.0, 900.0, 30.0) + mode)
        desktop.onInspect = { if (++looks == 2) desktop.elements += choices }
        assertTrue(closeCodeModes(desktop.client()) is Outcome.Ok)
        assertEquals(listOf(Input("click", "mode")), desktop.delivered)

        // They never came: nothing is pressed.
        val none = showing(inSession() + at("box", CODE_BOX_LABEL, "MultilineTextInput", 20.0, 700.0, 900.0, 30.0) + mode)
        assertTrue(closeCodeModes(none.client()) is Outcome.Ok)
        assertTrue(none.delivered.isEmpty())
    }
}
