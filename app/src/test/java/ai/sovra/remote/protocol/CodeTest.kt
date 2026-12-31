package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun observed(name: String): InspectResult = CodeFixtures.observed(name)

private fun screen(name: String): CodeScreen = checkNotNull(codeScreen(observed(name))) { "$name does not show Code" }

private const val REQUEST = "Build a website for our garden club"

/** Where Sovra offers to save the project that request starts. */
private const val SUGGESTED = "/Users/sam/Projects/website-garden-club"

private fun box(target: String, label: String?, role: String?, x: Double, y: Double, width: Double, height: Double, visible: Boolean = true) =
    UiElement(target, label, role, visible, null, null, null, null, Bounds(x, y, width, height))

/** Sovra's Start page asking where a new project should be saved, a folder already in its box. */
private fun saving(): FakeDesktop {
    val desktop = FakeDesktop()
    desktop.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
    desktop.elements += box("start", CODE_START, "Group", 256.0, 87.0, 1024.0, 707.0)
    desktop.elements += box("title", "Where should this be saved?", "Heading", 487.0, 150.0, 562.0, 43.0)
    desktop.elements += box("waiting", "The helper starts on this as soon as you choose: “$REQUEST”", "Note", 487.0, 260.0, 562.0, 20.0)
    desktop.elements += box("place", "The new project will be saved in $SUGGESTED", "Note", 563.0, 300.0, 410.0, 18.0)
    desktop.elements += box("path", CODE_SAVE_FOLDER_LABEL, "TextInput", 563.0, 326.0, 410.0, 20.0)
    desktop.elements += box("here", "Start here", "Button", 526.0, 380.0, 120.0, 36.0)
    desktop.elements += box("pick", "Choose another folder…", "Button", 656.0, 380.0, 220.0, 36.0)
    return desktop
}

class CodeTest {
    @Test
    fun readsTheStartPageAndTheRequestWaitingOnIt() {
        val code = screen("code-start-request")
        val start = checkNotNull(code.start)
        assertEquals(REQUEST, start.request)
        assertTrue(start.sends)
        assertEquals("Keep working on Garden site", start.keepWorking?.label)
        // A request from chat starts a new project: Sovra asks where to save it, with a
        // folder already in the box. What a box holds is not reported; Sovra says it.
        assertEquals(CODE_SAVE_FOLDER_LABEL, start.folder?.label)
        assertEquals(SUGGESTED, start.suggested)
        assertEquals("Start here", start.startHere?.label)
        assertEquals(
            "Your new project gets a folder of its own. Keep the one below, type another place, or choose a folder. Nothing is made until you start.",
            start.hint,
        )
        assertNull(code.conversation)
        assertNull(code.composer)
        assertNull(code.bar.project)
        assertNotNull(code.bar.projects)
        assertNull(code.problem)
    }

    @Test
    fun readsTheFolderSovraSuggestsEvenUnderTheEdgeOfASmallWindow() {
        val start = checkNotNull(screen("code-start-small").start)
        assertEquals(REQUEST, start.request)
        assertTrue(start.sends)
        assertEquals(SUGGESTED, start.suggested)
        val here = checkNotNull(start.startHere)
        // Not on the computer's screen: the page is scrolled to it before the press.
        assertFalse(here.element.visible)
        assertNotEquals(0, linesToReveal(start.frame, here.element))
    }

    @Test
    fun readsTheProjects() {
        val projects = checkNotNull(screen("code-projects").projects)
        assertTrue(projects.separateProjects)
        // The updated desktop fixture shows project rail items without an inline Resume row.
        assertEquals(listOf("garden-site", "old-blog", "recipe-box"), projects.projectEntries.map { it.name })
        assertTrue(projects.projectEntries.first().showing)
        assertEquals("Remove old-blog from the projects list", projects.projectEntries[1].remove?.label)
        assertTrue(projects.rows.isEmpty())
        assertEquals(CODE_PROJECT_SEARCH_LABEL, projects.search?.label)
        assertNull(projects.recent)
        assertNull(projects.archived)
        // The top-bar Projects button opens and closes the list.
        assertNull(projects.close)
        assertEquals("Projects", screen("code-projects").bar.projects?.label)
        // The way to the Start page, now that the top bar has no New project.
        assertEquals("Start something new", projects.startNew?.label)
        assertNull(screen("code-projects").bar.newProject)
        assertEquals("Sessions", screen("code-projects").bar.agents?.label)
        // The Start page is still there beside the list in a wide window.
        assertEquals(REQUEST, screen("code-projects").start?.request)
    }

    @Test
    fun readsOlderProjectSearchAndOverviewLabels() {
        val view = observed("code-projects")
        for (search in listOf("Find an agent or project", "Find a Code session")) {
            val old = view.copy(elements = view.elements.map {
                when (it.label) {
                    "Sessions" -> it.copy(label = "Agents")
                    CODE_PROJECT_SEARCH_LABEL -> it.copy(label = search)
                    else -> it
                }
            })
            val code = checkNotNull(codeScreen(old))
            assertEquals("Agents", code.bar.agents?.label)
            assertEquals(search, code.projects?.search?.label)
        }
    }

    @Test
    fun readsTheWholeConversationWhileTheHelperWorks() {
        val code = screen("code-working")
        val talk = checkNotNull(code.conversation)
        // The request has scrolled out of Sovra's window and is still read, first.
        assertEquals(CodeEntry.Request::class, talk.entries.first()::class)
        assertEquals(REQUEST, (talk.entries.first() as CodeEntry.Request).text)
        val reply = talk.entries[1] as CodeEntry.Reply
        // A long reply arrives whole.
        assertTrue(reply.text.startsWith("I'll set up the **garden club** site."))
        assertTrue(reply.text.length > 2000)
        assertFalse(reply.text.endsWith("…"))
        val steps = talk.entries.filterIsInstance<CodeEntry.Step>()
        assertEquals(listOf("Read package.json", "Run: npm install"), steps.map { it.what })
        assertEquals(listOf("Done", "Running"), steps.map { it.state })
        assertEquals("3 lines", steps[0].hint)
        assertEquals(false, steps[0].open)
        assertTrue(steps[0].canOpen)
        assertTrue(steps[1].running)
        assertEquals("added 12 packages\nauditing dependencies\nfound 0 vulnerabilities", steps[1].output)
        assertNull(talk.waiting)
        assertEquals(listOf("Read the project" to "Done", "Write the home page" to "Doing now", "Add the sign-up form" to "To do"), talk.plan.map { it.text to it.state })
        val working = checkNotNull(talk.working)
        assertEquals("Now: Run: npm install", working.headline)
        assertNotNull(working.elapsed)
        assertEquals(listOf("found 0 vulnerabilities", "Plan 1 of 3 done · 1 step done"), working.details)
        // Nothing of the plan or the status is mistaken for a step or a note.
        assertEquals(4, talk.entries.size)

        val composer = checkNotNull(code.composer)
        assertTrue(composer.working)
        assertEquals(CODE_BOX_LABEL, composer.box?.label)
        assertNull(composer.send)
        // One button names how much the helper asks; its choices are read when it is opened.
        assertEquals("Ask first", composer.mode)
        assertEquals("Ask first. Choose how much the helper asks before it acts", composer.modeButton?.label)
        assertTrue(composer.modes.isEmpty())
        assertEquals("Same as chat · Think a little", composer.setup?.label)
        assertEquals("garden-site", code.bar.project)
        assertEquals("Run", code.bar.run?.label)
        assertEquals(true, code.bar.run?.element?.disabled)
        assertNull(code.start)
    }

    @Test
    fun desktopKeepsBroaderPermissionsBehindMoreChoices() {
        val closed = checkNotNull(screen(CodeFixtures.APPROVAL).conversation?.waiting)
        assertEquals(listOf("Allow", "Decline"), closed.answers.map { it.label })
        assertEquals("More choices", closed.moreChoices?.label)
        assertEquals("Hide details", closed.details?.label)
        assertTrue(closed.note.orEmpty().contains("You chose Ask first, so it checks with you."))
        assertEquals("src/app.js", closed.change?.path)
        assertNull(closed.instead)
        val expanded = checkNotNull(screen(CodeFixtures.APPROVAL_MORE).conversation?.waiting)
        assertEquals(setOf("Allow", "Decline", "Always allow", "Allow all edits"), expanded.answers.map { it.label }.toSet())
        assertEquals("Tell it what to do instead", expanded.instead?.label)
        assertEquals("Fewer choices", expanded.moreChoices?.label)
    }

    @Test
    fun keepsTheReasonTheExactStepAndTheWarningApart() {
        val desktop = FakeDesktop()
        desktop.elements += listOf(
            box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0),
            box("log", CODE_CONVERSATION, "Log", 256.0, 87.0, 1024.0, 600.0),
            box("step", "Edit two files · Waiting for you", "ListItem", 300.0, 120.0, 900.0, 40.0),
            box("why", "You chose Ask first.", "Note", 320.0, 162.0, 650.0, 22.0),
            box("details", "Hide the exact step", "Button", 320.0, 188.0, 160.0, 44.0),
            box("exact", "Edit app.js and site.css", "Note", 320.0, 232.0, 500.0, 30.0),
            box("file1", "Changes to app.js\n+ added", "Figure", 320.0, 270.0, 500.0, 60.0),
            box("file2", "Changes to site.css\n− old", "Figure", 320.0, 335.0, 500.0, 60.0),
            box("warning", "Some changes are hidden.", "Note", 320.0, 403.0, 500.0, 30.0),
            box("allow", "Allow: Edit two files", "Button", 320.0, 460.0, 86.0, 44.0),
            box("no", "Decline", "Button", 410.0, 460.0, 86.0, 44.0),
            // A newer computer has an answer that this phone has no name for.
            box("later", "Ask me again in an hour", "Button", 320.0, 510.0, 200.0, 44.0),
            box("always", "Always allow: Edit two files", "Button", 320.0, 560.0, 120.0, 44.0),
        )
        val step = checkNotNull(codeScreen(desktop.snapshot())?.conversation?.waiting)
        assertEquals("You chose Ask first.", step.note)
        assertEquals("Edit app.js and site.css", step.exactStep)
        assertEquals("Some changes are hidden.", step.changeWarning)
        assertEquals(listOf("app.js", "site.css"), step.changes.map { it.path })
        assertEquals(listOf("Allow", "Decline", "Ask me again in an hour", "Always allow"), step.answers.map { it.label })
        assertEquals("Hide details", step.details?.label)
    }

    @Test
    fun readsApprovalChoicesAndDetailsWithoutTreatingThemAsAnswers() = runTest {
        val desktop = FakeDesktop()
        desktop.elements += listOf(
            box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0),
            box("log", CODE_CONVERSATION, "Log", 256.0, 87.0, 1024.0, 600.0),
            box("step", "Edit src/app.js · Waiting for you", "ListItem", 300.0, 120.0, 900.0, 40.0),
            box("reason", "You chose Ask first.", "Note", 320.0, 170.0, 440.0, 22.0),
            box("show", "Show the exact step it asks to take", "Button", 320.0, 210.0, 120.0, 36.0),
            box("allow", "Allow: Edit src/app.js", "Button", 320.0, 300.0, 80.0, 36.0),
            box("decline", "Decline", "Button", 410.0, 300.0, 80.0, 36.0),
            box("more", "More choices", "Button", 540.0, 300.0, 110.0, 36.0),
        )
        val client = desktop.client()
        fun step() = checkNotNull(codeScreen(desktop.snapshot())?.conversation?.waiting)
        assertEquals(listOf("Allow", "Decline"), step().answers.map { it.label })
        assertNull(step().instead)
        assertTrue(pressInCode(client, checkNotNull(step().details).element.ref()) is Outcome.Ok)
        assertTrue(pressInCode(client, checkNotNull(step().moreChoices).ref()) is Outcome.Ok)
        assertEquals(listOf(Input("click", "show"), Input("click", "more")), desktop.delivered)
        desktop.elements += box("exact", "Edit src/app.js", "Note", 320.0, 256.0, 450.0, 30.0)
        assertEquals("You chose Ask first.\nEdit src/app.js", step().note)
        desktop.elements += box("one", "Changes to a.js\n+ added", "Figure", 320.0, 350.0, 450.0, 30.0)
        desktop.elements += box("two", "Changes to b.js\n− removed", "Figure", 320.0, 390.0, 450.0, 30.0)
        assertEquals(listOf("a.js", "b.js"), step().changes.map { it.path })
    }

    @Test
    fun aReusedApprovalButtonCannotAuthorizeAnotherStepOnRetry() = runTest {
        val desktop = FakeDesktop()
        val step = box("step", "Edit src/app.js · Waiting for you", "ListItem", 300.0, 120.0, 900.0, 40.0)
        val button = box("all", "Allow all edits", "Button", 320.0, 300.0, 150.0, 36.0)
        desktop.elements += listOf(
            box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0),
            box("log", CODE_CONVERSATION, "Log", 256.0, 87.0, 1024.0, 600.0),
            step, button,
        )
        val reviewed = checkNotNull(codeScreen(desktop.snapshot())?.conversation?.waiting)
        desktop.churn = 1
        desktop.replyDelayMs = {
            if (desktop.requests.last() == "control:click") desktop.replace(step, step.copy(target = "another-step"))
            0L
        }
        val result = pressInCode(desktop.client(), button.ref(), reviewed)
        assertTrue(result is Outcome.Failed && result.code == ErrorCode.StaleObservation)
        assertEquals(1, desktop.requests.count { it == "control:click" })
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun readsAStepThatWaitsForAnAnswer() {
        val talk = checkNotNull(screen(CodeFixtures.APPROVAL_OLDER).conversation)
        val step = checkNotNull(talk.waiting)
        assertEquals("Edit src/app.js", step.what)
        assertEquals("Waiting for you", step.state)
        assertEquals("Your permission mode asks before this.", step.note)
        assertEquals(listOf("Allow", "Always allow", "Allow all edits", "Decline"), step.answers.map { it.label })
        // Declining with words of your own opens a box on the computer.
        assertEquals("Tell it what to do instead", step.instead?.label)
        assertNull(step.reply)
        val change = checkNotNull(step.change)
        assertEquals("src/app.js", change.path)
        assertEquals(2, change.added)
        assertEquals(2, change.removed)
        assertTrue(change.lines.contains(ChangeLine('+', "const title = 'Garden club';")))
        assertTrue(change.lines.contains(ChangeLine('−', "const title = 'Hello';")))
        assertTrue(change.lines.contains(ChangeLine(' ', "export function greet() {")))
        // Indentation inside a line survives.
        assertTrue(change.lines.contains(ChangeLine('−', "  return title;")))
        assertFalse(change.more)
        // The steps before it did not pick up its note or its answers.
        val earlier = talk.entries.filterIsInstance<CodeEntry.Step>().filter { it !== step }
        assertTrue(earlier.all { it.answers.isEmpty() && it.note == null && it.change == null })
        assertEquals("exit 0", earlier.last().hint)
    }

    @Test
    fun readsAQuestionWithItsAnswers() {
        val talk = checkNotNull(screen("code-question").conversation)
        val step = checkNotNull(talk.waiting)
        val question = checkNotNull(step.question)
        assertEquals("Sign-ups", question.heading)
        assertEquals("Where should sign-ups be kept?", question.text)
        assertEquals(listOf("A file", "A database"), question.options.map { it.label })
        assertEquals("Sign-ups: A file", question.options.first().element.label)
        assertEquals("Skip", question.skip?.label)
        // An answer in your own words is not one of the choices.
        assertEquals("Type your own answer", question.own?.label)
        assertNull(question.sendAnswers)
        assertTrue(step.answers.isEmpty())
        assertEquals("Now: Ask: Sign-ups", talk.working?.headline)
    }

    @Test
    fun readsAFinishedTurnWithItsChangeOpen() {
        val code = screen("code-done")
        val talk = checkNotNull(code.conversation)
        val edit = talk.entries.filterIsInstance<CodeEntry.Step>().first { it.what == "Edit src/app.js" }
        assertEquals("Done", edit.state)
        assertEquals(true, edit.open)
        assertEquals("src/app.js", edit.change?.path)
        assertFalse(edit.waiting)
        // A finished request can be gone back to, from beside it.
        val request = talk.entries.filterIsInstance<CodeEntry.Request>().last()
        assertEquals("Go back to before this request", request.rewind?.label)
        val notes = talk.entries.filterIsInstance<CodeEntry.Note>()
        assertEquals(listOf("Older messages were summarised to make room.", "Changed 1 file · +2 −2"), notes.map { it.text })
        assertTrue(notes.none { it.problem })
        assertNull(talk.working)
        assertNull(talk.waiting)
        val composer = checkNotNull(code.composer)
        assertFalse(composer.working)
        assertEquals("Undo changes", composer.undo?.label)
        assertEquals(true, composer.send?.disabled)
        assertNotEquals(true, code.bar.run?.element?.disabled)
    }

    @Test
    fun readsTheFilesAndWhatTheHelperChanged() {
        val code = screen("code-files")
        val files = checkNotNull(code.files)
        assertEquals(listOf("src", "README.md", "package.json"), files.rows.map { it.name })
        assertEquals(listOf(true, false, false), files.rows.map { it.folder })
        assertTrue(files.rows.all { it.depth == 0 })
        assertEquals("1 changed by the helper", files.changed?.label)
        assertEquals(true, files.changed?.chosen)
        assertEquals(listOf("app.js"), files.changes.map { it.label })
        assertEquals(CODE_FILE_SEARCH_LABEL, files.search?.label)
        // No file is open, so there is no viewer; the conversation is beside the files.
        assertNull(code.viewer)
        assertEquals("Sessions: 1 finished", code.bar.agents?.label)
        assertNotNull(code.conversation)
    }

    @Test
    fun readsAnOpenFileAndTheChangeToIt() {
        val changed = checkNotNull(screen("code-viewer-change").viewer)
        assertEquals(listOf("app.js"), changed.tabs.map { it.label })
        assertTrue(changed.tabs.single().chosen)
        assertEquals("Close app.js", changed.closeTab?.label)
        assertEquals("src/app.js", changed.change?.path)
        assertNull(changed.document)
        assertEquals("File", changed.switchBody?.label)

        val file = checkNotNull(screen("code-viewer-file").viewer)
        val document = checkNotNull(file.document)
        assertEquals("src/app.js", document.path)
        assertEquals("const title = 'Garden club';\nexport function greet() {\n  return `Welcome to \${title}`;\n}\n", document.text)
        assertFalse(document.more)
        assertNull(file.change)
        assertEquals("Changes", file.switchBody?.label)
        assertFalse(file.empty)
    }

    @Test
    fun readsWhicheverPaneANarrowWindowShows() {
        val talking = screen("code-narrow-conversation")
        assertNull(talking.files)
        assertNull(talking.viewer)
        val entries = checkNotNull(talking.conversation).entries
        assertEquals(listOf("Add a contact page", "The contact page is in `contact.html`.", "Write contact.html", "Changed 1 file · +1 −0"), entries.map {
            when (it) {
                is CodeEntry.Request -> it.text
                is CodeEntry.Reply -> it.text
                is CodeEntry.Step -> it.what
                is CodeEntry.Note -> it.text
            }
        })
        assertNotNull(talking.bar.files)

        val files = screen("code-narrow-files")
        assertNull(files.conversation)
        assertNull(files.composer)
        assertEquals(listOf("src", "README.md", "package.json"), checkNotNull(files.files).rows.map { it.name })
        assertEquals("Close", files.files?.close?.label)
        assertEquals("garden-site", files.bar.project)
    }

    @Test
    fun codeIsNeverMistakenForTheChat() {
        // Code's message box and an open file are multiline boxes; a chat message must not go there.
        for (name in listOf("code-working", "code-viewer-file", "code-narrow-conversation", "code-start-request")) {
            assertTrue(name, showsCode(observed(name)))
            assertNull(name, findComposer(observed(name)))
        }
        val chat = InspectResult(listOf(box("composer", "Message Sovra", "MultilineTextInput", 300.0, 700.0, 600.0, 56.0)), 1, false, "dark", 100, "r1")
        assertFalse(showsCode(chat))
        assertNull(codeScreen(chat))
        assertNotNull(findComposer(chat))
    }

    /** Sovra showing every session, or New session, with the projects list beside it in a wide window. */
    private fun overview(page: String, wide: Boolean = true): FakeDesktop {
        val legacy = "agent" in page
        val all = if (legacy) "All agents" else "All sessions"
        val desktop = FakeDesktop()
        desktop.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
        desktop.elements += box("projects", "Projects", "Button", 264.0, 42.0, 32.0, 36.0)
        if (wide) {
            desktop.elements += box("agents", if (legacy) "Agents: 1 working" else "Sessions: 1 working", "Button", 304.0, 42.0, 107.0, 36.0).copy(checked = page == all)
            desktop.elements += box("new", if (legacy) "New agent" else "New session", "Button", 419.0, 42.0, 132.0, 36.0)
            desktop.elements += box("list", "Projects", "List", 256.0, 87.0, 255.0, 707.0)
            desktop.elements += box("close", "Close", "Button", 471.0, 95.0, 32.0, 36.0)
        }
        desktop.elements += box("page", page, "Group", if (wide) 512.0 else 256.0, 87.0, if (wide) 768.0 else 1024.0, 707.0)
        desktop.elements += box("summary", "1 working", "Status", 540.0, 130.0, 300.0, 20.0)
        desktop.elements += box("stop", "Stop", "Button", 560.0, 300.0, 60.0, 36.0)
        desktop.onDeliver = { input ->
            if (input.target == "agents") {
                val shown = desktop.elements.first { it.target == "page" }
                desktop.elements.remove(shown)
                if (shown.label == all) {
                    desktop.elements.removeAll { it.target == "summary" || it.target == "stop" }
                    desktop.elements += box("files-button", "Files", "Button", 559.0, 42.0, 32.0, 36.0).copy(checked = false)
                    desktop.elements += box("log", CODE_CONVERSATION, "Log", 512.0, 87.0, 768.0, 552.0)
                } else desktop.elements += shown.copy(label = all)
            }
            if (input.target == "files-button") desktop.elements += box("files", "Files", "Group", 256.0, 87.0, 255.0, 707.0)
        }
        return desktop
    }

    @Test
    fun theComputersSessionsPageIsNotTakenForAConversation() = runTest {
        for (page in listOf("All sessions", "New session", "All agents", "New agent")) {
            val code = checkNotNull(codeScreen(overview(page).snapshot()))
            assertEquals(page, code.overview?.label)
            assertNull(code.conversation)
            // The session count is not Sovra being busy, and a session's Stop is not the message box's.
            assertNull(code.busy)
            assertNull(code.composer)
        }
        assertNull(screen("code-working").overview)
    }

    @Test
    fun comesBackFromSessionsToTheConversationLeavingTheListAlone() = runTest {
        for ((page, presses) in listOf("All sessions" to 1, "New session" to 2, "All agents" to 1, "New agent" to 2)) {
            val desktop = overview(page)
            val result = showCodeConversation(desktop.client())
            assertNotNull(codeScreen((result as Outcome.Ok).value)?.conversation)
            assertEquals(List(presses) { Input("click", "agents") }, desktop.delivered)
        }
        // A narrow window has its way back in the list of projects. When nothing comes of it, that is said and it is not pressed again.
        val narrow = overview("All sessions", wide = false)
        assertEquals(NOT_BACK, (showCodeConversation(narrow.client()) as Outcome.Failed).message)
        assertEquals(listOf(Input("click", "projects")), narrow.delivered)
    }

    @Test
    fun opensTheFilesWithoutClosingAListThatStandsBesideTheConversation() = runTest {
        val desktop = overview("New session")
        val result = showCodeFiles(desktop.client())
        assertNotNull(codeScreen((result as Outcome.Ok).value)?.files)
        assertEquals(listOf("agents", "agents", "files-button"), desktop.delivered.map { it.target })
    }

    @Test
    fun closesAListThatHidesTheFilesOnAnOlderComputer() = runTest {
        val desktop = FakeDesktop()
        desktop.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
        desktop.elements += box("files-button", "Files", "Button", 559.0, 42.0, 32.0, 36.0).copy(checked = true)
        desktop.elements += box("list", "Projects", "List", 256.0, 87.0, 255.0, 707.0)
        desktop.elements += box("close", "Close", "Button", 471.0, 95.0, 32.0, 36.0)
        desktop.elements += box("log", CODE_CONVERSATION, "Log", 865.0, 87.0, 415.0, 460.0)
        desktop.onDeliver = { input ->
            if (input.target == "close") {
                desktop.elements.removeAll { it.target == "list" || it.target == "close" }
                desktop.elements += box("files", "Files", "Group", 256.0, 87.0, 255.0, 707.0)
            }
        }
        assertTrue(showCodeFiles(desktop.client()) is Outcome.Ok)
        assertEquals(listOf(Input("click", "close")), desktop.delivered)
    }

    @Test
    fun leavesTheProjectsListOpenBesideTheStartPage() = runTest {
        val desktop = FakeDesktop().also { it.show(observed("code-projects")) }
        assertTrue(showCodeConversation(desktop.client()) is Outcome.Ok)
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun reachesTheStartPageThroughNewProject() = runTest {
        val desktop = FakeDesktop().also { it.show(observed("code-done")) }
        desktop.onDeliver = { input ->
            if (desktop.elements.firstOrNull { it.target == input.target }?.label == "New project") {
                desktop.show(observed("code-start-request"))
            }
        }
        assertTrue(openCodeFolder(desktop.client(), SUGGESTED) is Outcome.Ok)
        assertEquals(2, desktop.delivered.size)
    }

    @Test
    fun reachesTheStartPageThroughTheProjectsList() = runTest {
        val desktop = FakeDesktop().also { it.show(observed("code-done")) }
        // An older computer has no direct New project shortcut.
        desktop.elements.removeAll { it.label == "New project" }
        desktop.onDeliver = { input ->
            when (desktop.elements.firstOrNull { it.target == input.target }?.label) {
                "Projects" -> {
                    desktop.elements += box("list", "Projects", "List", 256.0, 87.0, 255.0, 707.0)
                    desktop.elements += box("start-new", "Start something new", "Button", 435.0, 95.0, 32.0, 36.0)
                }
                "Start something new" -> desktop.show(observed("code-start-request"))
            }
        }
        assertTrue(openCodeFolder(desktop.client(), SUGGESTED) is Outcome.Ok)
        assertEquals(3, desktop.delivered.size)
    }

    @Test
    fun pressesASettingWhereverTheSettingsStand() = runTest {
        // Beside the conversation, as in a wide window now: what shows is pressed at once.
        val beside = FakeDesktop().also { it.show(observed(CodeFixtures.MORE)) }
        val rename = beside.elements.first { it.label == "Rename" }
        assertTrue(pressInCode(beside.client(), rename.ref()) is Outcome.Ok)
        assertEquals(listOf(Input("click", rename.target)), beside.delivered)
        // Above it, as before: one drawn under the conversation is scrolled to first.
        val above = FakeDesktop()
        above.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
        above.elements += box("more", "More for this project", "Group", 256.0, 87.0, 1024.0, 700.0)
        above.elements += box("log", CODE_CONVERSATION, "Log", 256.0, 300.0, 1024.0, 300.0)
        above.elements += box("setting", "Archive", "Button", 270.0, 400.0, 90.0, 36.0)
        above.onDeliver = { input ->
            if (input.action == "scroll") {
                val now = above.elements.first { it.target == "setting" }
                above.replace(now, now.copy(bounds = now.bounds.copy(y = now.bounds.y + input.lines!! * 20.0)))
            }
        }
        assertTrue(pressInCode(above.client(), above.elements.last().ref()) is Outcome.Ok)
        assertEquals(listOf("scroll", "click"), above.delivered.map { it.action })
        assertEquals("more", above.delivered.first().target)
    }

    @Test
    fun whatScrolledOutOfAFrameStillBelongsToIt() {
        val frame = box("log", CODE_CONVERSATION, "Log", 865.0, 87.0, 415.0, 460.0)
        // On screen inside the frame, and scrolled out above and below it.
        assertTrue(within(frame, box("a", "x", "Article", 889.0, 100.0, 367.0, 40.0)))
        assertTrue(within(frame, box("b", "x", "Comment", 928.0, -1436.0, 328.0, 39.0, visible = false)))
        assertTrue(within(frame, box("c", "x", "ListItem", 906.0, 1722.0, 333.0, 18.0, visible = false)))
        // On screen below the frame: the message box area, which scrolled-out content overlaps.
        assertFalse(within(frame, box("d", "Ask first", "Button", 865.0, 584.0, 108.0, 36.0)))
        assertFalse(within(frame, box("e", "x", "Button", 865.0, 548.0, 311.0, 36.0)))
        // Not on screen yet inside the frame: clipped by some other scrolling part.
        assertFalse(within(frame, box("f", "x", "Button", 900.0, 200.0, 80.0, 36.0, visible = false)))
        // Another column.
        assertFalse(within(frame, box("g", "Open README.md", "Button", 260.0, 198.0, 247.0, 36.0)))
    }

    @Test
    fun readsAChangeLineByLine() {
        val change = checkNotNull(parseChange("Changes to a/b.kt\n  fun main() {\n−     old()\n+     new()\n⋯ \n\nMore lines changed than are shown here."))
        assertEquals("a/b.kt", change.path)
        assertEquals(
            listOf(ChangeLine(' ', "fun main() {"), ChangeLine('−', "    old()"), ChangeLine('+', "    new()"), ChangeLine('⋯', ""), ChangeLine(' ', "")),
            change.lines,
        )
        assertTrue(change.more)
        assertEquals(1, change.added)
        assertEquals(1, change.removed)
        // Text Sovra had to cut says so.
        assertTrue(checkNotNull(parseChange("Changes to a.kt\n+ one\n+ tw…")).more)
        assertFalse(checkNotNull(parseChange("Changes to a.kt\n+ one")).more)
        assertNull(parseChange("Something else"))
    }

    @Test
    fun scrollsAControlIntoTheWindowBeforePressingIt() = runTest {
        val desktop = FakeDesktop()
        desktop.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
        desktop.elements += box("log", CODE_CONVERSATION, "Log", 865.0, 87.0, 415.0, 460.0)
        val hidden = box("allow", "Allow: Edit src/app.js", "Button", 906.0, 1907.0, 74.0, 36.0, visible = false)
        desktop.elements += hidden
        desktop.onDeliver = { input ->
            // The conversation scrolls by what was asked; the button comes into the frame.
            if (input.action == "scroll" && input.target == "log") {
                val now = desktop.elements.first { it.target == "allow" }
                val y = now.bounds.y + (input.lines ?: 0) * 20.0
                desktop.replace(now, now.copy(visible = y >= 87.0 && y + 36.0 <= 547.0, bounds = now.bounds.copy(y = y)))
            }
        }
        val result = pressInCode(desktop.client(), hidden.ref())
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals("scroll", desktop.delivered.first().action)
        assertTrue(desktop.delivered.first().lines!! < 0)
        assertEquals(Input("click", "allow"), desktop.delivered.last())
        // Only what was needed: scrolls, then one press.
        assertEquals(1, desktop.delivered.count { it.action == "click" })
    }

    @Test
    fun aControlPartlyUnderTheFrameEdgeIsBroughtWhollyIntoIt() {
        val frame = box("log", CODE_CONVERSATION, "Log", 865.0, 87.0, 415.0, 460.0)
        // Its lower half is under the message box: a press would land on that instead.
        assertTrue(linesToReveal(frame, box("allow", "Allow", "Button", 906.0, 530.0, 74.0, 36.0)) < 0)
        assertTrue(linesToReveal(frame, box("allow", "Allow", "Button", 906.0, 70.0, 74.0, 36.0)) > 0)
        assertEquals(0, linesToReveal(frame, box("allow", "Allow", "Button", 906.0, 300.0, 74.0, 36.0)))
        // Something taller than the frame is as shown as it can be once its top is inside.
        assertEquals(0, linesToReveal(frame, box("change", "Changes to a", "Figure", 906.0, 100.0, 333.0, 900.0)))
    }

    @Test
    fun sendsThroughCodesOwnMessageBox() = runTest {
        val desktop = FakeDesktop().apply { supportsAtomicSend = false }
        desktop.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
        desktop.elements += box("log", CODE_CONVERSATION, "Log", 865.0, 87.0, 415.0, 460.0)
        desktop.elements += box("draft", CODE_BOX_LABEL, "MultilineTextInput", 882.0, 677.0, 381.0, 56.0)
        desktop.elements += box("send", "Send", "Button", 1174.0, 742.0, 90.0, 36.0)
        val (result, partial) = sendCodeRequest(desktop.client(), "Add a contact page\nwith a map")
        assertTrue(result.toString(), result is Outcome.Ok)
        assertFalse(partial)
        assertEquals(Input("click", "draft"), desktop.delivered.first())
        assertEquals(
            listOf(Input("type", text = "Add a contact page"), Input("key", key = "shift-enter"), Input("type", text = "with a map"), Input("key", key = "enter")),
            desktop.delivered.takeLast(4),
        )
    }

    @Test
    fun opensCodeAndBringsTheConversationBackBeforeSending() = runTest {
        val desktop = FakeDesktop().apply { supportsAtomicSend = false }
        desktop.element("nav-chat", "Chat", "Button", 122.0)
        desktop.element("nav-code", "Code", "Button", 152.0)
        desktop.onDeliver = { input ->
            when (input.target) {
                // Code opens on its files, as a narrow window does when they were left open.
                "nav-code" -> {
                    desktop.elements += box("root", CODE_WORKSPACE, "Group", 56.0, 34.0, 644.0, 540.0)
                    desktop.elements += box("files", "Files", "Group", 56.0, 131.0, 644.0, 443.0)
                    desktop.elements += box("close", "Close", "Button", 618.0, 139.0, 74.0, 36.0)
                }
                "close" -> {
                    desktop.elements.removeAll { it.target == "files" || it.target == "close" }
                    desktop.elements += box("log", CODE_CONVERSATION, "Log", 56.0, 131.0, 644.0, 236.0)
                    desktop.elements += box("draft", CODE_BOX_LABEL, "MultilineTextInput", 73.0, 457.0, 610.0, 56.0)
                }
            }
        }
        val (result, _) = sendCodeRequest(desktop.client(), "Fix the header")
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals(listOf("nav-code", "close", "draft"), desktop.delivered.filter { it.action == "click" }.map { it.target })
        assertEquals(Input("key", key = "enter"), desktop.delivered.last())
    }

    @Test
    fun folderConsentOnlyAppliesToTheQuestionAndPathReviewed() = runTest {
        val desktop = saving()
        val alert = box("missing", "This folder doesn't exist. Create it? /code/new", "Alert", 430.0, 430.0, 540.0, 150.0)
        val create = box("create", "Create the folder", "Button", 455.0, 510.0, 141.0, 32.0)
        val cancel = box("cancel", "Cancel", "Button", 620.0, 510.0, 100.0, 32.0)
        val path = box("full", "/code/new", "Note", 455.0, 465.0, 410.0, 18.0)
        desktop.elements.addAll(listOf(alert, path, create, cancel))
        val screen = codeScreen(desktop.snapshot())!!
        val review = checkNotNull(screen.start?.review)
        assertEquals("/code/new", review.folder)
        assertNull(screen.problem)
        desktop.replace(alert, alert.copy(label = "This folder doesn't exist. Create it? /code/different"))
        desktop.replace(path, path.copy(label = "/code/different"))
        val client = desktop.client()
        assertTrue(pressInCode(client, create.ref(), review) is Outcome.Failed)
        assertTrue(desktop.delivered.isEmpty())
        val next = checkNotNull(codeScreen(desktop.snapshot())?.start?.review)
        assertTrue(pressInCode(client, cancel.ref(), next) is Outcome.Ok)
        assertEquals(listOf(Input("click", "cancel")), desktop.delivered)
    }

    @Test
    fun opensAFolderByTypingItsPathNeverByThePicker() = runTest {
        val desktop = FakeDesktop()
        desktop.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
        desktop.elements += box("start", CODE_START, "Group", 256.0, 87.0, 1024.0, 707.0)
        desktop.elements += box("title", "What do you want to build?", "Heading", 487.0, 203.0, 562.0, 43.0)
        desktop.elements += box("pick", "Choose a folder…", "Button", 526.0, 357.0, 191.0, 36.0)
        desktop.elements += box("path", CODE_FOLDER_LABEL, "TextInput", 563.0, 423.0, 410.0, 20.0)
        val result = openCodeFolder(desktop.client(), " ~/Projects/garden-club ")
        assertTrue(result.toString(), result is Outcome.Ok)
        assertTrue(desktop.delivered.none { it.target == "pick" })
        assertEquals(Input("click", "path"), desktop.delivered.first())
        assertEquals(listOf(Input("type", text = "~/Projects/garden-club"), Input("key", key = "enter")), desktop.delivered.takeLast(2))
    }

    @Test
    fun startsInTheFolderSovraSuggestsWithSovrasOwnButton() = runTest {
        val desktop = saving()
        val result = openCodeFolder(desktop.client(), SUGGESTED)
        assertTrue(result.toString(), result is Outcome.Ok)
        // One press: nothing is typed over a folder that is already there.
        assertEquals(listOf(Input("click", "here")), desktop.delivered)
    }

    @Test
    fun typesAnotherPlaceOverTheFolderSovraSuggests() = runTest {
        val desktop = saving()
        val result = openCodeFolder(desktop.client(), "~/Sites/garden")
        assertTrue(result.toString(), result is Outcome.Ok)
        assertTrue(desktop.delivered.none { it.target == "here" || it.target == "pick" })
        assertEquals(Input("click", "path"), desktop.delivered.first())
        assertEquals(
            listOf(Input("key", key = "secondary-a"), Input("key", key = "backspace"), Input("type", text = "~/Sites/garden"), Input("key", key = "enter")),
            desktop.delivered.takeLast(4),
        )
    }

    @Test
    fun answersAQuestionInYourOwnWordsThroughSovrasOwnBox() = runTest {
        val desktop = FakeDesktop()
        desktop.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
        desktop.elements += box("log", CODE_CONVERSATION, "Log", 256.0, 87.0, 1024.0, 600.0)
        desktop.elements += box("step", "Ask: Sign-ups · Waiting for you", "ListItem", 300.0, 120.0, 900.0, 40.0)
        desktop.elements += box("asked", "Sign-ups: Where should sign-ups be kept?", "Legend", 320.0, 170.0, 860.0, 20.0)
        desktop.elements += box("file", "Sign-ups: A file", "Button", 320.0, 200.0, 80.0, 36.0)
        desktop.elements += box("own", "Type your own answer", "Button", 410.0, 200.0, 180.0, 36.0)
        desktop.elements += box("skip", "Skip", "Button", 600.0, 200.0, 60.0, 36.0)
        desktop.onDeliver = { input ->
            // Sovra opens its box under the card, named after the question.
            if (input.action == "click" && input.target == "own" && desktop.elements.none { it.target == "reply" }) {
                desktop.elements += box("reply", "Sign-ups", "TextInput", 320.0, 250.0, 600.0, 30.0)
                desktop.elements += box("send", "Send", "Button", 930.0, 248.0, 70.0, 36.0)
                desktop.elements += box("cancel", "Cancel", "Button", 1010.0, 248.0, 80.0, 36.0)
            }
        }
        val step = checkNotNull(codeScreen((desktop.client().inspect() as Outcome.Ok).value)?.conversation?.waiting)
        val own = checkNotNull(step.question?.own)
        val result = replyInCode(desktop.client(), own.ref(), " In a spreadsheet ")
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals(Input("click", "own"), desktop.delivered.first())
        assertTrue(desktop.delivered.contains(Input("type", text = "In a spreadsheet")))
        // Sent with the box's own Send, not the message box's, and never Cancel or a choice.
        assertEquals(Input("click", "send"), desktop.delivered.last())
        assertTrue(desktop.delivered.none { it.target in setOf("cancel", "file", "skip") })
    }

    @Test
    fun wordsForOneQuestionAreNeverTypedIntoTheNext() = runTest {
        fun desktop(text: String) = FakeDesktop().apply {
            codeSession = "garden"
            elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
            elements += box("log", CODE_CONVERSATION, "Log", 256.0, 87.0, 1024.0, 600.0)
            elements += box("step", "Ask: Sign-ups · Waiting for you", "ListItem", 300.0, 120.0, 900.0, 40.0)
            elements += box("asked", "Sign-ups: $text", "Legend", 320.0, 170.0, 860.0, 20.0)
            elements += box("own", "Type your own answer", "Button", 410.0, 200.0, 180.0, 36.0)
        }
        val read = checkNotNull(codeScreen((desktop("Where should they be kept?").client().inspect() as Outcome.Ok).value)?.conversation?.waiting)
        val own = checkNotNull(read.question?.own).ref()

        // The same step asks its next question already.
        val next = desktop("Who may see them?")
        assertEquals(ErrorCode.StaleObservation, (replyInCode(next.client(), own, "In a file", read, "garden") as Outcome.Failed).code)
        assertTrue(next.delivered.isEmpty())

        // It goes on to it while the box opens.
        val moves = desktop("Where should they be kept?")
        moves.onDeliver = {
            moves.elements.removeAll { it.target == "asked" }
            moves.elements += box("asked", "Sign-ups: Who may see them?", "Legend", 320.0, 170.0, 860.0, 20.0)
            moves.elements += box("reply", "Sign-ups", "TextInput", 320.0, 250.0, 600.0, 30.0)
        }
        assertEquals(ErrorCode.StaleObservation, (replyInCode(moves.client(), own, "In a file", read, "garden") as Outcome.Failed).code)
        assertEquals(listOf(Input("click", "own")), moves.delivered)

        // Another session took the page.
        val other = desktop("Where should they be kept?")
        other.onDeliver = {
            other.codeSession = "shop"
            other.elements += box("reply", "Sign-ups", "TextInput", 320.0, 250.0, 600.0, 30.0)
        }
        assertEquals(ErrorCode.StaleObservation, (replyInCode(other.client(), own, "In a file", read, "garden") as Outcome.Failed).code)
        assertEquals(listOf(Input("click", "own")), other.delivered)
    }

    @Test
    fun theBoxOpenUnderACardIsReadAsItsReplyNotItsAnswers() = runTest {
        val desktop = FakeDesktop()
        desktop.elements += listOf(
            box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0),
            box("log", CODE_CONVERSATION, "Log", 256.0, 87.0, 1024.0, 600.0),
            box("step", "Edit src/app.js · Waiting for you", "ListItem", 300.0, 120.0, 900.0, 40.0),
            box("allow", "Allow: Edit src/app.js", "Button", 320.0, 200.0, 80.0, 36.0),
            box("always", "Always allow: Edit src/app.js", "Button", 410.0, 200.0, 120.0, 36.0),
            box("decline", "Decline", "Button", 540.0, 200.0, 80.0, 36.0),
            box("instead", "Tell it what to do instead", "Button", 630.0, 200.0, 200.0, 36.0),
            box("reply", "What should the helper do instead?", "TextInput", 320.0, 250.0, 600.0, 30.0),
            box("send", "Send", "Button", 930.0, 248.0, 70.0, 36.0),
            box("cancel", "Cancel", "Button", 1010.0, 248.0, 80.0, 36.0),
        )
        val step = checkNotNull(codeScreen((desktop.client().inspect() as Outcome.Ok).value)?.conversation?.waiting)
        assertEquals(listOf("Allow", "Always allow", "Decline"), step.answers.map { it.label })
        assertEquals("instead", step.instead?.target)
        assertEquals(listOf("reply", "send", "cancel"), listOfNotNull(step.reply?.box, step.reply?.send, step.reply?.cancel).map { it.target })
    }

    @Test
    fun opensAProjectByNameAndSaysWhenItIsGone() = runTest {
        val desktop = FakeDesktop()
        desktop.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
        desktop.elements += box("projects", "Projects", "Button", 264.0, 42.0, 124.0, 36.0)
        desktop.onDeliver = { input ->
            when (input.target) {
                "projects" -> {
                    desktop.elements += box("list", "Projects", "List", 256.0, 87.0, 255.0, 707.0)
                    desktop.elements += box("find", CODE_PROJECT_SEARCH_LABEL, "TextInput", 283.0, 162.0, 201.0, 20.0)
                    desktop.elements += box("garden", "Resume Garden site", "Button", 306.0, 248.0, 189.0, 49.0)
                }
                "garden" -> desktop.elements += box("log", CODE_CONVERSATION, "Log", 865.0, 87.0, 415.0, 460.0)
            }
        }
        val client = desktop.client()
        assertTrue(openCodeProject(client, "Garden site") is Outcome.Ok)
        assertEquals(listOf("projects", "garden"), desktop.delivered.filter { it.action == "click" }.map { it.target })
        val missing = openCodeProject(client, "Old shop")
        assertTrue(missing is Outcome.Failed)
        // It looked for it with the list's own search before giving up.
        assertTrue(desktop.delivered.contains(Input("type", text = "Old shop")))
    }

    @Test
    fun readsTheChoicesOfHowMuchTheHelperAsksWhenTheirListIsOpen() {
        val composer = checkNotNull(screen(CodeFixtures.MODES).composer)
        assertEquals("Ask first", composer.mode)
        assertEquals(listOf("Ask first", "Edits allowed", "Plan only", "Auto"), composer.modes.map { it.label })
        assertEquals(listOf("Ask first"), composer.modes.filter { it.chosen }.map { it.label })
        assertEquals("Every edit and every changing command asks you first.", composer.modes.first().meaning)
        assertTrue(composer.modes.all { !it.meaning.isNullOrBlank() })
        // The list is drawn over the conversation; none of it is read as part of it.
        val talk = checkNotNull(screen(CodeFixtures.MODES).conversation)
        assertTrue(talk.entries.filterIsInstance<CodeEntry.Step>().all { it.answers.isEmpty() && it.question == null })
        assertEquals("Same as chat · Think a little", composer.setup?.label)
        assertEquals("Undo changes", composer.undo?.label)
    }

    @Test
    fun readsTheProjectsSettingsWithWhatEachIsSetTo() {
        val view = observed(CodeFixtures.MORE_OLDER)
        val code = checkNotNull(codeScreen(view))
        val page = codePanel(view, checkNotNull(code.more), "Project settings")
        assertEquals("Project settings", page.title)
        val actions = page.items.filterIsInstance<PageItem.Action>().map { it.element.label }
        // Everything in the settings, including what is further down than Sovra's window shows.
        assertTrue(actions.toString(), actions.containsAll(listOf("Rename", "Archive", "Copy draft", "Set up a model", "Instructions · 0", "Show thinking")))
        // The phone's own Back closes the settings: Sovra's button for it is not offered twice.
        assertFalse(actions.toString(), actions.contains("Close More"))
        // Nothing of the conversation drawn under the settings is taken for one of them.
        assertTrue(
            actions.toString(),
            actions.none { it in setOf("Save this answer to Saved work", "Undo changes", "Send", "Edit src/app.js · Done") || it?.endsWith("Choose how much the helper asks before it acts") == true || it?.contains(" · Think") == true },
        )
        assertTrue(page.items.none { it is PageItem.Text && it.text.startsWith("Changes to ") })
        // A picker is something to press, and says what it is set to.
        val settings = page.items.filterIsInstance<PageItem.Action>().mapNotNull { codeSetting(it.element) }
        assertEquals(
            listOf(
                "Who does the coding" to "Sovra",
                "Code session model" to "Use the chat model",
                "How much the helper thinks" to "Think a little",
                "Agent" to "Project default",
                "Language for new code" to "Let the helper decide",
            ),
            settings.map { it.name to it.value },
        )
        assertTrue(page.items.none { it is PageItem.Field })
        // The conversation is still read while the settings are open above it.
        assertNotNull(code.conversation)
    }

    @Test
    fun anOpenPickerShowsItsSearchBoxOnlyToTheChooser() {
        val view = observed(CodeFixtures.MORE_CHOICES)
        val code = checkNotNull(codeScreen(view))
        val page = codePanel(view, checkNotNull(code.more), "Project settings")
        assertTrue(page.items.none { it is PageItem.Field })
        val open = page.items.filterIsInstance<PageItem.Action>().mapNotNull { codeSetting(it.element) }.single { it.element.expanded == true }
        assertEquals("How much the helper thinks", open.name)
        assertTrue(view.elements.any { it.visible && it.label == PICKER_SEARCH_LABEL })
    }

    /**
     * Sovra lets another helper (for example Antigravity) do the coding. Who codes is a
     * setting like the others, and that helper's own choices take the place of Sovra's
     * model and thinking pickers, named in the helper's words.
     */
    @Test
    fun readsWhoDoesTheCodingAndThatHelpersOwnChoices() {
        val settings = listOf(
            box("code-helper", "Who does the coding: Grok", "ComboBox", 898.0, 300.0, 349.0, 36.0),
            box("code-helper-choice-1", "Model: Grok 4.7", "ComboBox", 898.0, 346.0, 349.0, 36.0),
            box("code-helper-choice-2", "Reasoning Effort: High", "ComboBox", 898.0, 392.0, 349.0, 36.0),
            box("code-language", "Language for new code: Let the helper decide", "ComboBox", 898.0, 438.0, 349.0, 36.0),
        ).map { checkNotNull(codeSetting(it)) }
        assertEquals(
            listOf(
                "Who does the coding" to "Grok",
                "Model" to "Grok 4.7",
                "Reasoning Effort" to "High",
                "Language for new code" to "Let the helper decide",
            ),
            settings.map { it.name to it.value },
        )
        // Sovra's own helper is named the same way.
        val sovraHelper = box("code-helper", "Who does the coding: Sovra", "ComboBox", 898.0, 300.0, 349.0, 36.0)
        assertEquals("Sovra", codeSetting(sovraHelper)?.value)
        // While that helper is not on the computer yet, Sovra offers a button, not a setting.
        assertNull(codeSetting(box("code-helper-setup", "Set up Grok", "Button", 898.0, 484.0, 142.0, 36.0)))
    }

    @Test
    fun choosesFromAPickerByTypingIntoItsSearchBox() = runTest {
        val desktop = FakeDesktop()
        desktop.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
        desktop.elements += box("more", "More for this project", "Group", 889.0, 111.0, 367.0, 502.0)
        desktop.elements += box("log", CODE_CONVERSATION, "Log", 865.0, 440.0, 415.0, 106.0)
        val picker = box("thinking", "How much the helper thinks: Think a little", "ComboBox", 898.0, 392.0, 349.0, 36.0).copy(expanded = false)
        desktop.elements += picker
        desktop.onDeliver = { input ->
            if (input.target == "thinking") {
                desktop.replace(desktop.elements.first { it.target == "thinking" }, picker.copy(expanded = true))
                desktop.elements += box("search", PICKER_SEARCH_LABEL, "TextInput", 926.0, 432.0, 313.0, 32.0)
            }
            if (input.key == "enter") desktop.elements.removeAll { it.target == "search" }
        }
        val result = chooseInCode(desktop.client(), picker.ref(), " Think hard ")
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals(
            listOf(
                Input("click", "thinking"), Input("click", "search"), Input("key", key = "secondary-a"), Input("key", key = "backspace"),
                Input("type", text = "Think hard"), Input("key", key = "enter"),
            ),
            desktop.delivered,
        )
    }

    @Test
    fun aSettingFurtherDownIsScrolledToBeforeItIsPressed() = runTest {
        val desktop = FakeDesktop()
        desktop.elements += box("root", CODE_WORKSPACE, "Group", 256.0, 34.0, 1024.0, 760.0)
        desktop.elements += box("more", "More for this project", "Group", 889.0, 111.0, 367.0, 502.0)
        desktop.elements += box("log", CODE_CONVERSATION, "Log", 865.0, 440.0, 415.0, 106.0)
        // Below where the conversation begins: Sovra has it clipped.
        val hidden = box("thinking-toggle", "Show thinking", "Button", 898.0, 568.0, 142.0, 36.0, visible = false)
        desktop.elements += hidden
        desktop.onDeliver = { input ->
            if (input.action == "scroll" && input.target == "more") {
                val now = desktop.elements.first { it.target == "thinking-toggle" }
                val y = now.bounds.y + (input.lines ?: 0) * 20.0
                desktop.replace(now, now.copy(visible = y + 36.0 <= 440.0, bounds = now.bounds.copy(y = y)))
            }
        }
        val result = pressInCode(desktop.client(), hidden.ref())
        assertTrue(result.toString(), result is Outcome.Ok)
        assertEquals("scroll", desktop.delivered.first().action)
        assertEquals("more", desktop.delivered.first().target)
        assertEquals(Input("click", "thinking-toggle"), desktop.delivered.last())
    }

    @Test
    fun chatPickerReadsClippedModelsAndScrollsBeforePressing() = runTest {
        val desktop = FakeDesktop()
        val viewport = box("viewport", "Chat model choices", "ScrollView", 20.0, 100.0, 400.0, 94.0)
        val field = box("search", "Search chat models", "TextInput", 20.0, 50.0, 300.0, 36.0)
        val cancel = modelCancel().copy(bounds = Bounds(20.0, 4.0, 180.0, 36.0))
        val clear = box("clear", "Clear", "Button", 336.0, 50.0, 48.0, 36.0)
        fun scrolled(offset: Double) {
            desktop.elements.clear()
            desktop.elements += listOf(viewport, field, cancel, clear,
                box("group", CHAT_MODELS, "RadioGroup", 20.0, 100.0 - offset, 400.0, 220.0))
            listOf("Garden writer", "Field notes", "Seed", "Kitchen helper", SHOW_MORE_MODELS).forEachIndexed { index, name ->
                val y = 104.0 + index * 44 - offset
                desktop.elements += modelButton("item$index", name, y, checked = index == 0).copy(visible = y >= 100 && y < 188)
            }
        }
        scrolled(0.0)
        val models = checkNotNull(chatModelChoices(desktop.elements))
        assertEquals(listOf("Garden writer", "Field notes", "Seed", "Kitchen helper"), models.choices.map { it.label })
        assertEquals("item4", models.more?.target)
        desktop.onDeliver = { if (it.action == "scroll") scrolled(132.0) }
        val client = desktop.client()
        assertTrue(chooseModel(client, CHAT_MODELS, "Kitchen helper") is Outcome.Ok)
        assertEquals(listOf("viewport", "item3"), desktop.delivered.map { it.target })
        val after = checkNotNull(chatModelChoices(desktop.elements))
        assertEquals("Garden writer", after.current)
        assertEquals(models.choices.map { it.label }, after.choices.map { it.label })
        assertEquals(cancel.target, after.opener?.target)
        scrolled(0.0)
        desktop.delivered.clear()
        assertTrue(pressInCode(client, models.more!!.ref()) is Outcome.Ok)
        assertEquals(listOf("viewport", "item4"), desktop.delivered.map { it.target })
    }

    @Test
    fun chatSearchOnlyChangesTheModelSearchField() = runTest {
        val desktop = FakeDesktop()
        desktop.elements += openChatModels()
        val client = desktop.client()
        val search = desktop.element("search", "Search chat models", "TextInput")
        val model = checkNotNull(chatModelChoices(desktop.elements))
        assertEquals(search.target, model.search?.target)
        assertTrue(searchChatModels(client, "  Anthropic  ") is Outcome.Ok)
        assertEquals(listOf(Input("click", "search"), Input("key", key = "secondary-a"),
            Input("key", key = "backspace"), Input("type", text = "Anthropic")), desktop.delivered)
        desktop.delivered.clear()
        assertTrue(searchChatModels(client, "") is Outcome.Ok)
        assertEquals(listOf("click", "key", "key"), desktop.delivered.map { it.action })
        desktop.delivered.clear()
        desktop.onDeliver = { if (it.target == "search") desktop.elements.clear() }
        assertTrue(searchChatModels(client, "Garden") is Outcome.Failed)
        assertEquals(listOf(Input("click", "search")), desktop.delivered)
        desktop.delivered.clear()
        desktop.elements += search
        assertTrue(searchChatModels(client, "Garden") is Outcome.Failed)
        assertTrue(desktop.delivered.isEmpty())
        val noMatch = modelGroup(CHAT_MODELS)
        desktop.elements += noMatch
        desktop.elements += box("note", "No matching models. Try another name.", "Note", 32.0, 110.0, 280.0, 30.0)
        desktop.element("current", "Current model: Garden writer", "Status")
        assertEquals("No matching models. Try another name.", chatModelChoices(desktop.elements)?.empty)
        assertEquals("Garden writer", chatModelChoices(desktop.elements)?.current)
    }

    /** The same names the computer offers, tapped rather than typed into Search... */
    @Test
    fun changesTheChatAndCodeModelByPressingItsName() = runTest {
        val closed = listOf(box("chip", "Garden writer$CHANGE_CHAT_SUFFIX", "Button", 20.0, 700.0, 280.0, 36.0))
        val shut = checkNotNull(chatModelChoices(closed))
        assertEquals("Garden writer", shut.current)
        assertTrue(shut.choices.isEmpty())
        assertFalse(shut.open)

        val chat = openChatModels()
        val offered = checkNotNull(chatModelChoices(chat))
        assertEquals(listOf("Field notes", "Garden writer", "Kitchen helper"), offered.choices.map { it.label })
        assertEquals("Garden writer", offered.current)
        assertEquals(listOf("Garden writer"), offered.choices.filter { it.chosen }.map { it.label })
        assertTrue(offered.choices.all { it.element.role == "Button" })
        assertNull(offered.empty)

        val none = checkNotNull(chatModelChoices(emptyChatModels()))
        assertEquals(NO_OTHER_MODELS, none.empty)
        assertEquals(listOf("Garden writer"), none.choices.map { it.label })
        assertTrue(none.choices.all { it.chosen })

        val code = openCodeModels()
        val project = checkNotNull(codeModelChoices(code))
        assertEquals(listOf(CHAT_MODEL, "Field notes", "Garden writer", "Kitchen helper"), project.choices.map { it.label })
        assertEquals(listOf(CHAT_MODEL), project.choices.filter { it.chosen }.map { it.label })
        val setting = checkNotNull(code.firstNotNullOfOrNull { codeSetting(it) })
        assertEquals(SETTING_MODEL, setting.name)
        assertEquals(CHAT_MODEL, setting.value)

        val desktop = FakeDesktop()
        desktop.elements += chat
        val client = desktop.client()
        val chosen = chooseModel(client, CHAT_MODELS, "Field notes")
        assertTrue(chosen.toString(), chosen is Outcome.Ok)
        assertEquals(listOf(Input("click", "field")), desktop.delivered)
        assertTrue(desktop.delivered.none { it.action == "type" })
        desktop.delivered.clear()
        val cancelled = cancelModelChange(client, CHAT_MODELS)
        assertTrue(cancelled.toString(), cancelled is Outcome.Ok)
        assertEquals(listOf(Input("click", "cancel")), desktop.delivered)

        desktop.elements.clear()
        desktop.elements += emptyChatModels()
        desktop.delivered.clear()
        val missing = chooseModel(client, CHAT_MODELS, "Field notes")
        assertTrue(missing is Outcome.Failed)
        assertTrue(desktop.delivered.isEmpty())
        assertTrue(desktop.delivered.none { it.action == "type" })

        desktop.elements.clear()
        desktop.elements += closed
        desktop.delivered.clear()
        desktop.onDeliver = null
        val stayed = cancelModelChange(client, CHAT_MODELS)
        assertTrue(stayed.toString(), stayed is Outcome.Ok)
        assertTrue(desktop.delivered.isEmpty())
        desktop.onDeliver = { input ->
            if (input.target == "chip") {
                desktop.elements.clear()
                desktop.elements += openChatModels()
            }
        }
        val opened = chooseModel(client, CHAT_MODELS, "Field notes")
        assertTrue(opened.toString(), opened is Outcome.Ok)
        assertEquals(listOf(Input("click", "chip"), Input("click", "field")), desktop.delivered)
        assertTrue(desktop.delivered.none { it.action == "type" })

        desktop.elements.clear()
        desktop.elements += pagedChatModels()
        desktop.delivered.clear()
        desktop.onDeliver = { input ->
            if (input.target == "more") {
                desktop.elements.removeAll { it.target == "more" }
                desktop.elements += modelButton("field", "Field notes", 200.0)
            }
        }
        val paged = chooseModel(client, CHAT_MODELS, "Field notes")
        assertTrue(paged.toString(), paged is Outcome.Ok)
        assertEquals(listOf(Input("click", "more"), Input("click", "field")), desktop.delivered)
        assertTrue(desktop.delivered.none { it.action == "type" })

        desktop.elements.clear()
        desktop.elements += code
        desktop.delivered.clear()
        desktop.onDeliver = null
        val kitchen = chooseModel(client, CODE_MODELS, "Kitchen helper")
        assertTrue(kitchen.toString(), kitchen is Outcome.Ok)
        assertEquals(listOf(Input("click", "kitchen")), desktop.delivered)
        desktop.delivered.clear()
        val leave = cancelModelChange(client, CODE_MODELS)
        assertTrue(leave.toString(), leave is Outcome.Ok)
        assertEquals(listOf(Input("click", "cancel")), desktop.delivered)
    }

    @Test
    fun aStepSovraRefusedKeepsItsReasonAndIsMarkedRefused() {
        val element = box("s1", "Run dd", "ListItem", 0.0, 0.0, 100.0, 20.0)
        fun step(state: String, note: String?) = CodeEntry.Step(element, "dd if=/dev/zero of=/dev/sda", state, null, null, note, null, emptyList(), emptyList(), null)
        val blocked = step("Blocked", "Not allowed: this would erase a disk.")
        assertTrue(blocked.failed)
        assertTrue(blocked.refused)
        assertEquals("Not allowed: this would erase a disk.", blocked.note)
        assertTrue(step("Didn't work", "Not allowed: outside this project.").refused)
        assertFalse(step("Declined", "You said no.").refused)
        assertFalse(step("Done", null).refused)
    }

    @Test
    fun aModeIsNamedOnceWithItsMeaning() {
        val element = box("m1", "Auto: Auto: runs every step…", "Button", 0.0, 0.0, 100.0, 20.0)
        assertEquals("Auto" to "runs every step…", modeChoice("Auto: Auto: runs every step…", element).let { it.label to it.meaning })
        assertEquals("Auto" to "runs every step…", modeChoice("Auto: runs every step…", element).let { it.label to it.meaning })
        assertEquals("Ask first" to "asks before every change", modeChoice("Ask first: asks before every change", element).let { it.label to it.meaning })
        // Said twice over, or in other letters, the name still goes; a mode with no meaning has none.
        assertEquals("runs every step…", modeMeaning("Auto", "auto: Auto: runs every step…"))
        assertNull(modeChoice("Plan", element).meaning)
    }

    private var serial = 0

    private fun added(label: String, role: String, x: Double, y: Double, width: Double = 120.0, height: Double = 24.0): UiElement {
        serial += 1
        return box("added$serial", label, role, x, y, width, height)
    }

    /** A real observation with more elements, and labels changed. */
    private fun observedWith(name: String, adding: List<UiElement> = emptyList(), relabel: Map<String, String> = emptyMap()): InspectResult {
        val view = observed(name)
        val elements = view.elements.map { element -> relabel[element.label]?.let { element.copy(label = it) } ?: element }
        return view.copy(elements = elements + adding, total = elements.size + adding.size)
    }

    @Test
    fun readsTheGoalAndTheButtonsItsStateAllows() {
        val paused = observedWith("code-working", listOf(
            added("Goal", "Group", 300.0, 641.0, 700.0, 30.0),
            added("Goal paused: Make the shop searchable", "Status", 310.0, 644.0),
            added("Goal paused: Make the shop searchable. Show goal details", "Button", 450.0, 644.0),
            added("Resume goal", "Button", 600.0, 644.0),
            added("Clear goal", "Button", 750.0, 644.0),
        ))
        val goal = checkNotNull(codeScreen(paused)?.goalCard)
        assertEquals(GoalState.Paused, goal.state)
        assertEquals("Make the shop searchable", goal.objective)
        assertEquals("Goal paused: Make the shop searchable", goal.status)
        assertNull(goal.pause)
        assertEquals("Resume goal", goal.resume?.label)
        assertEquals("Clear goal", goal.clear?.label)
        // Nothing of it is read as a step or a note of the conversation.
        assertEquals(codeScreen(observed("code-working"))?.conversation, codeScreen(paused)?.conversation)
        val active = observedWith("code-working", listOf(
            added("Goal", "Group", 300.0, 641.0, 700.0, 30.0),
            added("Goal active: Make the shop searchable", "Status", 310.0, 644.0),
            added("Pause goal", "Button", 600.0, 644.0),
            added("Clear goal", "Button", 750.0, 644.0),
        ))
        assertEquals(GoalState.Active, codeScreen(active)?.goalCard?.state)
        assertEquals("Pause goal", codeScreen(active)?.goalCard?.pause?.label)
        assertNull("an agent with no goal shows none", codeScreen(observed("code-working"))?.goalCard)
    }

    @Test
    fun readsTheQuestionWhenASessionWithAGoalIsGivenAnother() {
        assertEquals("This session already has a goal. Add these words to it, or start them as a separate goal?", GOAL_CHOICE)
        checkGoalChoice(GOAL_CHOICE)
        checkGoalChoice("This agent already has a goal. Add these words to it, or start them as a separate goal?")
        assertNull(codeScreen(observed("code-working"))?.goalChoice)
    }

    private fun checkGoalChoice(question: String) {
        val asked = observedWith("code-working", listOf(
            added(question, "Group", 300.0, 641.0, 700.0, 30.0),
            added(question, "Label", 310.0, 643.0),
            added("“Also search by price”", "Label", 310.0, 644.0),
            added("Add these words to its current goal", "Button", 450.0, 644.0),
            added("Start these words as a separate goal", "Button", 600.0, 644.0),
            added("Cancel and keep the words in the box", "Button", 750.0, 644.0),
        ))
        val choice = checkNotNull(codeScreen(asked)?.goalChoice)
        assertEquals("“Also search by price”", choice.words)
        assertEquals("Add these words to its current goal", choice.add.label)
        assertEquals("Start these words as a separate goal", choice.separate?.label)
        assertEquals("Cancel and keep the words in the box", choice.cancel?.label)
    }

    @Test
    fun aSettingThatWaitsForTheStepShowsItsValueWithACaption() {
        assertEquals("Grok 4 Fast" to "Grok 4 Fast from its next step", splitSetting("Grok 4 Fast from its next step"))
        assertEquals("Grok" to "Grok is working. You can switch when it finishes this step.", splitSetting("Grok. Grok is working. You can switch when it finishes this step."))
        assertEquals("claude-haiku-5.5" to null, splitSetting("claude-haiku-5.5"))
        assertNull(splitSetting("Think a little").second)
        assertTrue(heldNote("Think hard from its next step"))
        assertFalse(heldNote("Draft saved"))
    }

    @Test
    fun theMoreSheetShowsWhatWaitsForTheStepAndStopAndSwitch() {
        val waits = "Grok is working. You can switch when it finishes this step."
        fun under(name: String) = observed("code-more").elements.single { it.label == name }.bounds.let { it.y + it.height + 1 }
        val who = under("Who does the coding: Sovra")
        val thinking = under("How much the helper thinks: Think a little")
        val view = observedWith("code-more", listOf(
            added(waits, "Status", 882.0, who, 300.0, 20.0),
            added("Stop Grok now and choose who does the coding", "Button", 1190.0, who, 70.0, 20.0),
            added("Think hard from its next step", "Status", 882.0, thinking, 300.0, 20.0),
        ), mapOf("Who does the coding: Sovra" to "Who does the coding: Grok. $waits"))
        val page = codePanel(view, checkNotNull(codeScreen(view)?.more), "Project settings")
        val pickers = page.items.filterIsInstance<PageItem.Picker>()
        assertEquals(listOf("Who does the coding"), pickers.map { it.name })
        assertEquals("Grok", pickers.first().value)
        val texts = page.items.filterIsInstance<PageItem.Text>().map { it.text }
        assertEquals("said once", 1, texts.count { it == waits })
        assertTrue(texts.contains("Think hard from its next step"))
        val actions = page.items.filterIsInstance<PageItem.Action>().map { it.element.label }
        assertTrue(actions.contains("Stop Grok now and choose who does the coding"))
        assertTrue("a setting with nothing waiting is as before", actions.contains("How much the helper thinks: Think a little"))
        // Tapped, the setting says its value and when it takes hold.
        val setting = checkNotNull(codeSetting(pickers.first().element))
        assertEquals(Triple("Who does the coding", "Grok", waits), Triple(setting.name, setting.value, setting.caption))
    }
}

/** A named model button. `checked` is the one in use. */
private fun modelButton(target: String, label: String, y: Double, checked: Boolean = false) =
    box(target, label, "Button", 32.0, y, 280.0, 36.0).copy(checked = if (checked) true else null)

private fun modelGroup(name: String) = box("group", name, "RadioGroup", 20.0, 100.0, 400.0, 220.0)

private fun modelCancel() = box("cancel", CANCEL_MODEL_CHANGE, "Button", 20.0, 340.0, 180.0, 36.0)

private fun openChatModels() = listOf(
    modelGroup(CHAT_MODELS), modelButton("field", "Field notes", 112.0), modelButton("garden", "Garden writer", 156.0, checked = true),
    modelButton("kitchen", "Kitchen helper", 200.0), modelCancel(),
)

private fun emptyChatModels() = listOf(
    modelGroup(CHAT_MODELS), modelButton("garden", "Garden writer", 112.0, checked = true),
    box("empty", NO_OTHER_MODELS, "Note", 32.0, 160.0, 280.0, 24.0), modelCancel(),
)

private fun pagedChatModels() = listOf(
    modelGroup(CHAT_MODELS), modelButton("garden", "Garden writer", 112.0, checked = true),
    modelButton("more", SHOW_MORE_MODELS, 156.0), modelCancel(),
)

private fun openCodeModels() = listOf(
    modelGroup(CODE_MODELS), modelButton("chat", CHAT_MODEL, 112.0, checked = true), modelButton("field", "Field notes", 156.0),
    modelButton("garden", "Garden writer", 200.0), modelButton("kitchen", "Kitchen helper", 244.0), modelCancel(),
    box("combo", "$SETTING_MODEL: $CHAT_MODEL", "ComboBox", 20.0, 40.0, 360.0, 36.0),
)
