package ai.sovra.remote.protocol

import ai.sovra.remote.data.AgentCenter
import ai.sovra.remote.data.GitState
import ai.sovra.remote.data.ProjectGit
import ai.sovra.remote.protocol.GitFixtures.BRANCH
import ai.sovra.remote.protocol.GitFixtures.PROJECT
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class ProjectGitTest {
    private fun snapshot(name: String) = parseGit(GitFixtures.report(name))!!
    private val preview = snapshot("preview")
    private val read = GitOperation(PROJECT, GitAction.Preview, BRANCH, request = preview.request)

    @Test fun optionalGitNeverHidesOrdinaryAgents() {
        val old = JsonObject(GitFixtures.board() - "git_available")
        assertFalse(parseAgents(old)!!.gitAvailable)
        assertNull(parseAgents(old)!!.git)
        val broken = parseAgents(GitFixtures.board(JsonObject(emptyMap())))!!
        assertTrue(broken.gitAvailable)
        assertNull(broken.git)
        assertEquals("alerts", broken.agents.single().id)
        val board = parseAgents(GitFixtures.board(GitFixtures.report("list")))!!
        assertEquals("main", board.git!!.target)
        assertEquals(listOf("main", BRANCH), board.git.branches.map { it.name })
        assertEquals("/projects/alerts", board.git.branches.last().folder)
        assertEquals(listOf("alerts.md", "garden.css"), preview.files)
        assertEquals(2L, preview.commits)
        assertEquals(GitPhase.Merging, snapshot("merging").phase)
        assertEquals(GitPhase.Updating, snapshot("updating").phase)
        assertEquals(GitPhase.Done, snapshot("done").phase)
        assertEquals(GitPhase.Blocked, snapshot("blocked").phase)
    }

    @Test fun mergeAndPullHaveSeparateConfirmationsPinnedToReviewedCommits() {
        assertNull(preview.confirmed("Check tests", false))
        assertNull(snapshot("blocked").confirmed("", true))
        assertNull(preview.copy(commits = 0).confirmed("", true))
        val merge = preview.confirmed("Check tests", true)!!
        val wire = AgentRequest.Git(merge).toJson()
        assertEquals("git", wire.textField("act"))
        assertEquals("merge", wire.textField("action"))
        assertEquals("main", wire.textField("target"))
        assertEquals("a".repeat(40), wire.textField("head"))
        assertEquals(BRANCH, wire.textField("source"))
        assertEquals("b".repeat(40), wire.textField("tip"))
        assertEquals("Check tests", wire.textField("instructions"))
        assertEquals(true, wire.flag("confirmed"))
        assertFalse("upstream" in wire)
        assertNotEquals(merge.request, preview.request)
        assertNotEquals(merge.request, preview.confirmed("Check tests", true)!!.request)
        val pull = snapshot("list").confirmed("", false)!!
        val pullWire = AgentRequest.Git(pull).toJson()
        assertEquals("pull", pullWire.textField("action"))
        assertEquals("origin/main", pullWire.textField("upstream"))
        assertEquals("a".repeat(40), pullWire.textField("head"))
        assertFalse("source" in pullWire || "tip" in pullWire || "instructions" in pullWire)
        assertNotNull(pull.copy(confirmed = false).problem())
        assertNull(snapshot("list").copy(upstream = "").confirmed("", true))
        assertNull(preview.copy(head = "abc").confirmed("", true))
        assertNull(preview.copy(source = "-option").confirmed("", true))
        assertNull(preview.copy(source = "main").confirmed("", true))
        assertNotNull(preview.confirmed("🍀".repeat(500), true))
        assertNull(preview.confirmed("🍀".repeat(501), true))
        assertNull(preview.confirmed("a\u0000b", true))
    }

    @Test fun staleSnapshotsCannotEnableOrRepeatWrites() = runTest {
        val controller = ProjectGit()
        val sent = mutableListOf<AgentRequest>()
        suspend fun ask(request: AgentRequest): Outcome<AgentReply> {
            sent += request
            return ok(AgentReply())
        }
        val loading = async { controller.run(read, ask = ::ask) }
        yield()
        controller.observe(preview.copy(request = "other"))
        controller.observe(preview.copy(project = "/other"))
        controller.observe(preview.copy(source = "other"))
        assertTrue(controller.state.value.waiting)
        assertNull(controller.state.value.report)
        controller.observe(preview)
        loading.await()
        val merge = preview.confirmed("", false)!!.copy(request = snapshot("merging").request)
        controller.run(merge.copy(tip = "c".repeat(40)), preview, ::ask)
        controller.run(merge, preview.copy(request = "stale"), ::ask)
        assertEquals(1, sent.size)
        val action = async { controller.run(merge, preview, ::ask) }
        yield()
        controller.observe(snapshot("merging"))
        assertTrue(controller.state.value.waiting)
        assertEquals(snapshot("merging").steps, controller.state.value.report!!.steps)
        controller.run(merge, preview, ::ask)
        controller.observe(snapshot("done"))
        action.await()
        controller.observe(snapshot("merging"))
        assertEquals(snapshot("done"), controller.state.value.report)
        assertEquals(2, sent.size)
    }

    @Test fun theBranchesThatWereReadStayKnownWhileTheyAreReadAgain() = runTest {
        val git = ProjectGit()
        val list = snapshot("list")
        val first = GitOperation(PROJECT, GitAction.List, request = list.request)
        git.run(first) { git.observe(list); ok(AgentReply()) }
        assertEquals(list, git.state.value.report)
        assertNull(git.state.value.before)

        val again = first.copy(request = "again")
        val reading = async { git.run(again) { ok(AgentReply()) } }
        yield()
        assertTrue(git.state.value.waiting)
        assertNull(git.state.value.report)
        assertEquals(list, git.state.value.before)
        // The computer never answers: that ends too, and they are known for the next time still.
        reading.await()
        assertFalse(git.state.value.waiting)
        assertNotNull(git.state.value.problem)
        assertEquals(list, git.state.value.branches)
        val newer = list.copy(request = "newer", head = "e".repeat(40))
        git.run(first.copy(request = "newer")) { git.observe(newer); ok(AgentReply()) }
        assertEquals(newer, git.state.value.branches)
    }

    @Test fun unknownOutcomeTimesOutWithoutResending() = runTest {
        val desktop = FakeDesktop().apply { paired = true }
        val client = desktop.client()
        val answers = mutableListOf<JsonObject>()
        desktop.onAgent = { answers += it; null }
        desktop.dropReplyFor = "merge"
        val git = ProjectGit()
        git.run(read) { git.observe(preview); ok(AgentReply()) }
        // Wire encoding leaves the virtual test clock. Drop the real reply first,
        // then let virtual time run out while the controller waits for a snapshot.
        val operation = preview.confirmed("", false)!!
        val unknown = client.agent(AgentRequest.Git(operation))
        assertEquals(ErrorCode.OutcomeUnknown, (unknown as Outcome.Failed).code)
        var attempts = 0
        git.run(operation, preview) { attempts++; unknown }
        assertEquals(1, attempts)
        assertEquals("merge", answers.single().textField("action"))
        assertNotNull(git.state.value.problem)
        assertFalse(git.state.value.waiting)
    }

    @Test fun agentPollCarriesTheMatchingReport() = runBlocking {
        val desktop = FakeDesktop().apply {
            paired = true
            onAgent = { null }
            onRead = { if (it.textField("kind") == "agents") GitFixtures.board(GitFixtures.report("preview")) else null }
        }
        val center = AgentCenter()
        center.git.run(read) { center.act(desktop.client(), it) }
        assertEquals(preview, center.git.state.value.report)
        assertEquals(1, desktop.requests.count { it == "agent:preview" })
    }

    @Test fun onlyAnIdleMatchingHelperCanCheckAndItForcesAnotherReview() = runTest {
        val board = parseAgents(GitFixtures.board())!!
        val helper = board.gitHelpers(PROJECT, BRANCH).single()
        assertTrue(board.gitHelpers("/elsewhere", BRANCH).isEmpty())
        assertTrue(board.gitHelpers(PROJECT, "main").isEmpty())
        assertNull(helper.copy(state = AgentState.Working).prepareGit("Check tests"))
        assertNull(helper.copy(state = AgentState.NeedsYou).prepareGit("Check tests"))
        val request = helper.prepareGit("Check tests")!!
        assertEquals(helper.id, request.agent)
        assertTrue(request.text.contains("Do not change files, commit, merge, pull, or push"))
        val center = AgentCenter()
        center.checklist(PROJECT, BRANCH, "Check tests")
        center.checklist("/elsewhere", BRANCH, "Other work")
        center.showProject("/elsewhere")
        assertEquals("Check tests", center.drafts.value.checklists[PROJECT to BRANCH])
        center.git.run(read) { center.git.observe(preview); ok(AgentReply()) }
        center.git.check(preview, request) {
            assertEquals(request, it)
            // The Send request triggers a board refresh still holding the previous review.
            center.git.observe(preview)
            ok(AgentReply())
        }
        assertFalse(center.git.state.value.waiting)
        assertNull(center.git.state.value.report)
        center.git.run(preview.confirmed("", false)!!, preview) { fail("Stale merge"); ok(AgentReply()) }
        center.reset()
        assertTrue(center.drafts.value.checklists.isEmpty())
        assertEquals(GitState(), center.git.state.value)
    }
}
