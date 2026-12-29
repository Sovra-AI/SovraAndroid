package ai.sovra.remote.protocol

import ai.sovra.remote.ui.emptyAgentsFilterNote
import ai.sovra.remote.ui.filterCountLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeReadoutExtensionsTest {
    private fun el(
        target: String,
        label: String?,
        role: String?,
        x: Double = 0.0,
        y: Double = 0.0,
        width: Double = 1000.0,
        height: Double = 800.0,
        visible: Boolean = true,
        disabled: Boolean? = null,
        checked: Boolean? = null,
        expanded: Boolean? = null,
    ) = UiElement(
        target = target,
        label = label,
        role = role,
        visible = visible,
        disabled = disabled,
        checked = checked,
        selected = null,
        expanded = expanded,
        bounds = Bounds(x, y, width, height),
    )

    private fun inspect(vararg elements: UiElement): InspectResult {
        val list = elements.toList()
        return InspectResult(
            elements = list,
            total = list.size,
            truncated = false,
            appearance = "light",
            interfaceScalePercent = 100,
            revision = "rev-1",
        )
    }

    private fun card(
        id: String,
        title: String,
        project: String = "shop",
        branch: String? = "main",
        helper: String = "sovra",
        state: AgentState = AgentState.Working,
        doing: String = "",
        lastWords: String = "",
    ) = AgentCard(
        id = id,
        title = title,
        project = project,
        branch = branch,
        helper = helper,
        ownCopy = false,
        state = state,
        label = state.wire,
        sinceMs = 1L,
        doing = doing,
        steps = 0L,
        plan = null,
        filesChanged = 0L,
        sharedFiles = 0L,
        lastWords = lastWords,
        asks = emptyList(),
        projectFolder = "/projects/$project",
    )

    @Test
    fun parsesReviewChangesGroup() {
        val snapshot = inspect(
            el("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0),
            el("bar-rev", REVIEW_BAR_LABEL, "Button", 400.0, 10.0, 120.0, 30.0),
            el("rev", REVIEW_CHANGES, "Group", 100.0, 60.0, 900.0, 700.0),
            el("base", REVIEW_BASE_LABEL, "TextInput", 120.0, 80.0, 300.0, 30.0),
            el("cmp", REVIEW_COMPARE, "Button", 430.0, 80.0, 80.0, 30.0),
            el("cls", REVIEW_CLOSE, "Button", 920.0, 80.0, 30.0, 30.0),
            el("st", "2 files differ from the last commit · 1 reviewed", "Status", 120.0, 120.0, 400.0, 20.0),
            el("m1", "Mark reviewed: src/App.kt", "Button", 700.0, 160.0, 150.0, 28.0),
            el("f1", "Changes to src/App.kt\n+ val x = 1\n− val x = 0", "Figure", 120.0, 200.0, 800.0, 80.0),
            el("m2", "Reviewed: README.md", "Button", 700.0, 300.0, 150.0, 28.0, checked = true),
        )
        val screen = checkNotNull(codeScreen(snapshot))
        assertEquals("bar-rev", screen.bar.review?.target)
        val review = checkNotNull(screen.review)
        assertEquals("base", review.compareInput?.target)
        assertEquals("cmp", review.compareButton?.target)
        assertEquals("cls", review.close?.target)
        assertEquals("2 files differ from the last commit · 1 reviewed", review.status)
        assertEquals(2, review.files.size)
        val first = review.files[0]
        assertEquals("src/App.kt", first.path)
        assertFalse(first.reviewed)
        assertEquals(1, first.change?.added)
        assertEquals(1, first.change?.removed)
        val second = review.files[1]
        assertEquals("README.md", second.path)
        assertTrue(second.reviewed)
        assertNull(second.change)
    }

    @Test
    fun parsesSessionHeadingQueuedMessagesAttachmentsAndComposerExtras() {
        val snapshot = inspect(
            el("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0),
            el("hdr", "Checkout polish", "Heading", 200.0, 60.0, 220.0, 28.0),
            el("ren", "Rename Checkout polish", "Button", 430.0, 60.0, 28.0, 28.0),
            el("log", CODE_CONVERSATION, "Log", 200.0, 100.0, 800.0, 420.0),
            el("req", "Make buttons larger", "Comment", 300.0, 120.0, 600.0, 40.0),
            el("fork", FORK_LABEL, "Button", 230.0, 126.0, 28.0, 28.0),
            el("rew", "Go back to before this request", "Button", 262.0, 126.0, 28.0, 28.0),
            el("work", "Thinking through layout", "Status", 220.0, 200.0, 400.0, 24.0),
            el("q1", "${QUEUED_NEXT_STEP_PREFIX}Check dark theme", "Status", 200.0, 530.0, 800.0, 30.0),
            el("q1-rm", "Remove “Check dark theme”", "Button", 950.0, 531.0, 28.0, 28.0),
            el("q2", "${QUEUED_WHEN_DONE_PREFIX}Run unit tests", "Status", 200.0, 565.0, 800.0, 30.0),
            el("q2-send", "Send now", "Button", 860.0, 566.0, 80.0, 28.0),
            el("q2-rm", "Remove “Run unit tests”", "Button", 950.0, 566.0, 28.0, 28.0),
            el("q3", "${QUEUED_HELD_PREFIX}Update changelog", "Status", 200.0, 600.0, 800.0, 30.0),
            el("q3-send", "Send now", "Button", 860.0, 601.0, 80.0, 28.0),
            el("q3-rm", "Remove “Update changelog”", "Button", 950.0, 601.0, 28.0, 28.0),
            el("att-g", ATTACHED_GROUP, "Group", 200.0, 636.0, 800.0, 30.0),
            el("att-1", "Remove diagram.png", "Button", 210.0, 638.0, 28.0, 26.0),
            el("box", CODE_BOX_LABEL, "MultilineTextInput", 200.0, 675.0, 700.0, 60.0),
            el("undo", "Undo changes", "Button", 200.0, 745.0, 100.0, 30.0),
            el("redo", REDO_LABEL, "Button", 310.0, 745.0, 100.0, 30.0),
            el("att-btn", ATTACH_LABEL, "Button", 420.0, 745.0, 100.0, 30.0),
            el("send", "Send", "Button", 920.0, 745.0, 80.0, 30.0),
        )
        val screen = checkNotNull(codeScreen(snapshot))
        assertEquals("Checkout polish", screen.sessionHeading?.title)
        assertEquals("ren", screen.sessionHeading?.rename?.target)
        val request = screen.conversation?.entries?.single() as CodeEntry.Request
        assertEquals("rew", request.rewind?.target)
        assertEquals("fork", request.fork?.target)
        assertEquals("Thinking through layout", screen.conversation?.working?.headline)
        val composer = checkNotNull(screen.composer)
        assertEquals("undo", composer.undo?.target)
        assertEquals("redo", composer.redo?.target)
        assertEquals("att-btn", composer.attach?.target)
        assertEquals(listOf("diagram.png"), composer.attachments.map { it.name })
        assertEquals(3, composer.queued.size)
        assertEquals(QueuedDelivery.NextStep, composer.queued[0].delivery)
        assertEquals("Check dark theme", composer.queued[0].text)
        assertNull(composer.queued[0].sendNow)
        assertEquals("q1-rm", composer.queued[0].remove?.target)
        assertEquals(QueuedDelivery.WhenDone, composer.queued[1].delivery)
        assertEquals("q2-send", composer.queued[1].sendNow?.target)
        assertEquals("q2-rm", composer.queued[1].remove?.target)
        assertEquals(QueuedDelivery.Held, composer.queued[2].delivery)
        assertEquals("q3-send", composer.queued[2].sendNow?.target)
        assertEquals("q3-rm", composer.queued[2].remove?.target)
    }

    @Test
    fun queuedMessageNeverMasksWorkingStatus() {
        val snapshot = inspect(
            el("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0),
            el("log", CODE_CONVERSATION, "Log", 200.0, 100.0, 800.0, 500.0),
            el("q1", "${QUEUED_NEXT_STEP_PREFIX}Do not treat as working", "Status", 200.0, 120.0, 600.0, 30.0),
        )
        assertNull(codeScreen(snapshot)?.conversation?.working)
    }

    @Test
    fun parsesLiveOutputAndTerminalSwitcher() {
        val snapshot = inspect(
            el("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0),
            el("see-bar", "See it running: http://localhost:3000", "Button", 700.0, 10.0, 150.0, 30.0),
            el("runs-bar", "Runs on Pi 5 · pi@kitchen.local. Change where it runs", "Button", 860.0, 10.0, 200.0, 30.0),
            el("live", LIVE_OUTPUT_GROUP, "Group", 600.0, 60.0, 580.0, 420.0),
            el("live-h", "http://localhost:3000", "Heading", 620.0, 70.0, 280.0, 28.0),
            el("live-s", "Running", "Status", 910.0, 74.0, 100.0, 20.0),
            el("live-reload", "Load the page again", "Button", 620.0, 110.0, 120.0, 28.0),
            el("live-open", "Open in browser", "Button", 750.0, 110.0, 120.0, 28.0),
            el("live-start", "Start", "Button", 880.0, 110.0, 80.0, 28.0),
            el("term", TERMINAL_GROUP, "Group", 0.0, 500.0, 1200.0, 280.0),
            el("tabs", TERMINALS_GROUP, "Group", 20.0, 510.0, 260.0, 30.0),
            el("t1", "Terminal 1, showing", "Button", 24.0, 512.0, 100.0, 26.0, checked = true),
            el("t2", "Show terminal 2", "Button", 130.0, 512.0, 100.0, 26.0),
            el("add", OPEN_ANOTHER_TERMINAL, "Button", 290.0, 512.0, 30.0, 26.0),
            el("earlier", EARLIER_OUTPUT_STATUS, "Status", 340.0, 512.0, 260.0, 26.0),
            el("newest", BACK_TO_NEWEST, "Button", 610.0, 512.0, 120.0, 26.0),
            el("out", "$ npm test\nAll green", "Terminal", 20.0, 550.0, 1160.0, 200.0),
        )
        val screen = checkNotNull(codeScreen(snapshot))
        assertEquals("see-bar", screen.bar.seeRunning?.element?.target)
        assertEquals("runs-bar", screen.bar.runsOn?.element?.target)
        val live = checkNotNull(screen.liveOutput)
        assertEquals("http://localhost:3000", live.heading)
        assertEquals("Running", live.status)
        assertEquals(3, live.buttons.size)
        assertEquals(listOf("Open in browser", "Start"), live.computerOnlyButtons.map { it.label })
        assertTrue(isComputerOnlyLiveButton("See it running"))
        assertTrue(isComputerOnlyLiveButton("See it running: http://localhost:5173"))
        assertTrue(isComputerOnlyLiveButton("Open this page in your own browser"))
        assertTrue(isComputerOnlyLiveButton("Open in my browser"))
        assertFalse(isComputerOnlyLiveButton("Load the page again"))

        val term = checkNotNull(screen.terminal)
        assertEquals(2, term.tabs.size)
        assertTrue(term.tabs[0].showing)
        assertEquals(1, term.tabs[0].number)
        assertFalse(term.tabs[1].showing)
        assertEquals(2, term.tabs[1].number)
        assertEquals("add", term.openAnother?.target)
        assertTrue(term.showingEarlier)
        assertEquals("newest", term.backToNewest?.target)
        assertEquals("$ npm test\nAll green", term.output)
    }

    @Test
    fun parsesGitMapPickerAndOverview() {
        val pickerSnapshot = inspect(
            el("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0),
            el("git-btn", "Git", "Button", 120.0, 10.0, 60.0, 30.0),
            el("git", GIT_MAP_GROUP, "ScrollView", 0.0, 50.0, 1200.0, 750.0),
            el("p1", "Show Git for Shop", "Button", 40.0, 120.0, 200.0, 34.0),
            el("p2", "Show Git for Garden", "Button", 40.0, 160.0, 200.0, 34.0),
        )
        val picker = checkNotNull(codeScreen(pickerSnapshot))
        assertEquals("git-btn", picker.bar.git?.target)
        assertFalse(picker.gitMap!!.reviewMode)
        assertEquals(listOf("Shop", "Garden"), picker.gitMap!!.projectButtons.map { it.label })

        val overviewSnapshot = inspect(
            el("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0),
            el("git", GIT_MAP_GROUP, "ScrollView", 0.0, 50.0, 1200.0, 750.0),
            el("ref", GIT_REFRESH_LABEL, "Button", 960.0, 70.0, 120.0, 30.0),
            el("srch", GIT_SEARCH_LABEL, "TextInput", 40.0, 110.0, 300.0, 32.0),
            el("f-all", "Git filter: All", "Button", 360.0, 110.0, 60.0, 32.0, checked = true),
            el("f-wt", "Git filter: Worktrees", "Button", 430.0, 110.0, 90.0, 32.0),
            el("st", "2 worktrees · 4 local branches", "Status", 40.0, 150.0, 300.0, 20.0),
            el("pull", GIT_REVIEW_PULL, "Button", 40.0, 200.0, 120.0, 30.0),
            el("merge", "Review merge of feat/nav into main", "Button", 170.0, 200.0, 220.0, 30.0),
        )
        val map = checkNotNull(codeScreen(overviewSnapshot)?.gitMap)
        assertEquals("ref", map.refresh?.target)
        assertEquals("srch", map.search?.target)
        assertEquals(listOf("All", "Worktrees"), map.filters.map { it.label })
        assertTrue(map.filters[0].chosen)
        assertEquals("2 worktrees · 4 local branches", map.status)
        assertEquals("pull", map.reviewPull?.target)
        assertEquals(listOf("Review merge of feat/nav into main"), map.reviewMerges.map { it.label })

        val reviewSnapshot = inspect(
            el("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0),
            el("git-r", GIT_REVIEW_GROUP, "Group", 0.0, 50.0, 1200.0, 750.0),
            el("st", "Checking commits…", "Status", 40.0, 80.0, 300.0, 20.0),
        )
        assertTrue(checkNotNull(codeScreen(reviewSnapshot)?.gitMap).reviewMode)
    }

    @Test
    fun parsesProjectLabelsSavedCountsRemoveAndShowAll() {
        assertNull(parseProjectButtonLabel("Project Shop. Copy its folder path"))
        assertNull(parseProjectButtonLabel("Show all projects (4 more)"))
        assertEquals(
            CodeProjectLabel("Shop", false, null, 0, false),
            parseProjectButtonLabel("Show project Shop"),
        )
        assertEquals(
            CodeProjectLabel("Shop", true, "2 sessions · 1 saved", 1, false),
            parseProjectButtonLabel("Project Shop, showing, 2 sessions · 1 saved"),
        )
        assertEquals(
            CodeProjectLabel("Garden", false, "1 needs you, 3 saved", 3, true),
            parseProjectButtonLabel("Show project Garden, 1 needs you, 3 saved"),
        )
        val snapshot = inspect(
            el("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0),
            el("list", "Projects", "List", 0.0, 50.0, 260.0, 700.0),
            el("p1", "Project Shop, showing, 2 sessions · 1 saved", "Button", 10.0, 80.0, 220.0, 40.0, checked = true),
            el("p2", "Show project Garden, 1 saved", "Button", 10.0, 130.0, 190.0, 40.0),
            el("p2-rm", "Remove Garden from the projects list", "Button", 205.0, 136.0, 28.0, 28.0),
            el("more", "Show all projects (4 more)", "Button", 10.0, 190.0, 200.0, 32.0),
        )
        val projects = checkNotNull(codeScreen(snapshot)?.projects)
        assertEquals(2, projects.projectEntries.size)
        assertEquals("Shop", projects.projectEntries[0].name)
        assertTrue(projects.projectEntries[0].showing)
        assertEquals(1, projects.projectEntries[0].savedCount)
        assertEquals("Garden", projects.projectEntries[1].name)
        assertEquals("p2-rm", projects.projectEntries[1].remove?.target)
        assertEquals(4, projects.moreProjectsCount)
        assertEquals("more", projects.showAllProjects?.target)
    }

    @Test
    fun parsesMoreAdditionsGoalServicesAndWhereRuns() {
        val snapshot = inspect(
            el("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0),
            el("more", "More for this project", "Group", 800.0, 50.0, 400.0, 750.0),
            el("sav-h", MORE_SAVING, "Heading", 820.0, 120.0, 360.0, 24.0),
            el("cp-in", CHECKPOINT_INPUT, "TextInput", 820.0, 150.0, 240.0, 30.0),
            el("cp-go", SAVE_CHECKPOINT_SUBMIT, "Button", 820.0, 185.0, 140.0, 30.0),
            el("try-in", TRY_NAME_INPUT, "TextInput", 820.0, 225.0, 240.0, 30.0),
            el("try-go", START_THIS_TRY, "Button", 820.0, 260.0, 140.0, 30.0),
            el("goal", "Goal", "Group", 820.0, 320.0, 360.0, 60.0),
            el("g-det", "Goal active: Ship dark mode. Show goal details", "Button", 824.0, 326.0, 28.0, 28.0),
            el("g-st", "Goal active: Ship dark mode", "Status", 860.0, 330.0, 200.0, 20.0),
            el("g-p", "Pause goal", "Button", 1070.0, 326.0, 50.0, 28.0),
            el("g-c", "Clear goal", "Button", 1125.0, 326.0, 50.0, 28.0),
            el("svc", SERVICES_GROUP, "Group", 820.0, 400.0, 360.0, 70.0),
            el("svc-1", "Add GitHub to Connections", "Button", 830.0, 430.0, 200.0, 30.0),
            el("conn", "Where this project runs", "Group", 820.0, 490.0, 360.0, 80.0),
            el("conn-c", "Board or computer: Raspberry Pi 5", "ComboBox", 830.0, 520.0, 160.0, 30.0),
            el("conn-a", WHERE_RUNS_ADDRESS, "TextInput", 1000.0, 520.0, 160.0, 30.0),
        )
        val screen = checkNotNull(codeScreen(snapshot))
        assertEquals("g-det", screen.goalCard?.details?.target)
        assertEquals(listOf("GitHub"), screen.services?.services?.map { it.name })
        assertEquals("Raspberry Pi 5", screen.whereRuns?.targetValue)
        assertEquals("conn-a", screen.whereRuns?.address?.target)

        val more = codeMore(snapshot, checkNotNull(screen.more))
        val fields = more.saving.filterIsInstance<MoreItem.Field>()
        assertEquals(2, fields.size)
        assertEquals(SAVE_CHECKPOINT_SUBMIT, fields[0].submit?.label)
        assertEquals(START_THIS_TRY, fields[1].submit?.label)
        assertEquals("Ship dark mode", more.goal?.objective)
        assertEquals("g-det", more.goal?.details?.target)
        assertEquals(listOf("GitHub"), more.services?.services?.map { it.name })
        assertEquals("Raspberry Pi 5", more.whereRuns?.targetValue)
    }

    @Test
    fun agentFiltersAndProviderLabelsWork() {
        assertEquals("Sovra", providerLabel(""))
        assertEquals("Sovra", providerLabel("sovra"))
        assertEquals("Claude Code", providerLabel("claude"))
        assertEquals("Claude Code", providerLabel("claude-code"))
        assertEquals("Codex", providerLabel("codex"))
        assertEquals("Antigravity", providerLabel("antigravity"))
        assertEquals("Grok", providerLabel("grok"))
        assertEquals("OpenCode", providerLabel("opencode"))
        assertEquals("CustomHelper", providerLabel("CustomHelper"))

        val cards = listOf(
            card("1", "Fix checkout", project = "shop", branch = "feat/pay", helper = "claude-code", state = AgentState.NeedsYou, doing = "Asking to edit cart"),
            card("2", "Add dark mode", project = "docs", branch = "ui/dark", helper = "codex", state = AgentState.Working, doing = "Editing theme"),
            card("3", "Write tests", project = "shop", branch = "test/core", helper = "sovra", state = AgentState.Finished, lastWords = "All unit tests pass"),
            card("4", "Old run", project = "notes", branch = null, helper = "claude", state = AgentState.Stuck, doing = "Rate limited"),
            card("5", "Quiet run", project = "notes", branch = "main", helper = "antigravity", state = AgentState.Quiet),
        )

        assertEquals(5, AgentFilter.ALL.count(cards))
        assertEquals(1, AgentFilter.NEEDS_YOU.count(cards))
        assertEquals(1, AgentFilter.WORKING.count(cards))
        assertEquals(3, AgentFilter.FINISHED.count(cards))
        assertEquals("Needs you · 1", filterCountLabel(AgentFilter.NEEDS_YOU, cards))
        assertEquals(listOf("Antigravity", "Claude Code", "Codex", "Sovra"), availableProviders(cards))

        assertEquals(listOf("1", "4"), filterAgents(cards, provider = "claude").map { it.id })
        assertEquals(listOf("1"), filterAgents(cards, status = AgentFilter.NEEDS_YOU, provider = "Claude Code").map { it.id })
        assertEquals(listOf("2"), filterAgents(cards, query = "THEME").map { it.id })
        assertEquals(listOf("3"), filterAgents(cards, query = "unit tests pass").map { it.id })
        assertEquals(listOf("1"), filterAgents(cards, query = "feat/pay").map { it.id })
        assertEquals(listOf("5"), filterAgents(cards, query = "antigravity").map { it.id })
        assertTrue(emptyAgentsFilterNote(AgentFilter.WORKING, "Codex", "missing").contains("“missing”"))
    }

    @Test
    fun projectGitFiltersSearchBranchesAndHelpers() {
        val main = GitBranch("main", "11111111", "/projects/shop", "Initial commit")
        val feat = GitBranch("feat/adaptive", "22222222", "/worktrees/adaptive", "Two-pane layout")
        val old = GitBranch("chore/cleanup", "33333333", "", "Remove unused imports")
        val branches = listOf(main, feat, old)
        val helper = card("a1", "Polish sidebar", project = "shop", branch = "feat/adaptive", helper = "claude-code")
        val helpers = mapOf("feat/adaptive" to listOf(helper))

        assertEquals(3, filterBranches(branches, ProjectGitFilter.ALL).size)
        assertEquals(listOf("main", "feat/adaptive"), filterBranches(branches, ProjectGitFilter.WORKTREES).map { it.name })
        assertEquals(listOf("chore/cleanup"), filterBranches(branches, ProjectGitFilter.OTHER).map { it.name })
        assertEquals(listOf("feat/adaptive"), filterBranches(branches, query = "worktrees/adaptive").map { it.name })
        assertEquals(listOf("feat/adaptive"), filterBranches(branches, query = "polish sidebar", helpersByBranch = helpers).map { it.name })
        assertEquals(listOf("feat/adaptive"), filterBranches(branches, query = "claude code", helpersByBranch = helpers).map { it.name })
        assertEquals(listOf("chore/cleanup"), filterBranches(branches, query = "unused imports").map { it.name })
    }
}
