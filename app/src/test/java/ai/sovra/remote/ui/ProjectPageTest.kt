package ai.sovra.remote.ui

import ai.sovra.remote.data.MeetingNotebook
import ai.sovra.remote.data.NotebookState
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.ChatList
import ai.sovra.remote.protocol.ChatSummary
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.LibraryKind
import ai.sovra.remote.protocol.LibraryPage
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.LibraryQuery
import ai.sovra.remote.protocol.MAX_DATA_PAGE
import ai.sovra.remote.protocol.MeetingComputer
import ai.sovra.remote.protocol.MeetingDraft
import ai.sovra.remote.protocol.MeetingList
import ai.sovra.remote.protocol.MeetingSummary
import ai.sovra.remote.protocol.fail
import ai.sovra.remote.protocol.ok
import ai.sovra.remote.protocol.textField
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectPageTest {
    private val kitchen = LibraryProject("kitchen", "Kitchen", 3)
    private val garden = LibraryProject("garden", "Garden", 1)

    private fun item(id: String, kind: LibraryKind, updated: Long = 1) =
        LibraryItem(id, id, kind, updated, listOf("kitchen"), "kitchen", "")

    private fun page(next: Long?, vararg items: LibraryItem) = LibraryPage(listOf(kitchen), items.toList(), next)

    private fun found(next: Long?, vararg items: LibraryItem) = page(next, *items).let { first ->
        ProjectItems(first.projects, first.items.map { SelectedWork(it, LibraryQuery("kitchen")) }, unread = kindsToAsk(first))
    }

    private fun chat(id: String) = ChatSummary(id, id, false, false, 1, "", 1)
    private fun meeting(id: String, updated: Long) = MeetingSummary(id, id, 1, 1, updated, 0)

    private fun lines(
        chats: ChatList? = ChatList(emptyList(), 0, null, true), items: ProjectItems? = found(null),
        meetings: List<MeetingSummary>? = emptyList(), openChat: String? = null, ownDraft: String? = null, otherDraft: Boolean = false,
        itemsFailed: Boolean = false, editing: String? = null,
    ) = projectLines(
        chats, chatsFailed = false, openChat = openChat, items = items, itemsFailed = itemsFailed,
        meetings = meetings, meetingsFailed = false, ownDraft = ownDraft, editing = editing, otherDraft = otherDraft,
    )

    private fun List<PageLine>.under(section: ProjectSection): List<PageLine> =
        dropWhile { it != firstOrNull { line -> line is PageLine.Title && line.section == section } }.drop(1).takeWhile { it !is PageLine.Title }

    // ---- What goes where ----

    @Test fun everySectionIsAlwaysThereInTheSameOrder() {
        val nothing = projectLines(null, false, null, null, false, null, false)
        val some = lines(ChatList(listOf(chat("a")), 1, null, true), found(null, item("f", LibraryKind.File)), listOf(meeting("m", 1)))
        val names = listOf("Boards", "Chats", "Files and notes", "Meetings", "Artifacts", "Ask about this project")
        for (page in listOf(nothing, lines(), some)) {
            assertEquals(names, page.filterIsInstance<PageLine.Title>().map { it.section.title })
            assertEquals(page.size, page.map { it.key }.toSet().size)
        }
    }

    @Test fun itemsAreSharedOutNewestFirstAndAtMostThree() {
        val page = lines(items = found(
            null,
            item("report", LibraryKind.Saved, 9), item("plan", LibraryKind.File, 8), item("call", LibraryKind.Recording, 7),
            item("visit", LibraryKind.Meeting, 6), item("ideas", LibraryKind.Note, 5), item("photos", LibraryKind.Folder, 4),
            item("old", LibraryKind.File, 3), item("list", LibraryKind.Saved, 2), item("older", LibraryKind.Saved, 1),
        ))
        fun names(section: ProjectSection) = page.under(section).filterIsInstance<PageLine.Work>().map { it.work.item.id }
        assertEquals(listOf("plan", "ideas", "photos"), names(ProjectSection.Files))
        assertEquals(listOf("report", "call", "list"), names(ProjectSection.Artifacts))
        // Nothing but the things themselves takes a line, and the heading leads to all of them.
        for (section in listOf(ProjectSection.Files, ProjectSection.Artifacts)) assertEquals(NEWEST, page.under(section).size)
        fun title(section: ProjectSection) = page.filterIsInstance<PageLine.Title>().single { it.section == section }
        assertEquals("See all" to "See all files and notes", title(ProjectSection.Files).let { it.all to it.says })
        assertEquals("See all" to "See all artifacts", title(ProjectSection.Artifacts).let { it.all to it.says })
        // A saved meeting has a section of its own, which the notebook fills.
        assertFalse(page.any { it is PageLine.Work && it.work.item.id == "visit" })
    }

    @Test fun allFilesAndNotesStartWithAKindThatExists() {
        assertEquals(LibraryKind.Note, found(null, item("ideas", LibraryKind.Note), item("report", LibraryKind.Saved)).first(FILE_KINDS))
        assertEquals(LibraryKind.File, found(null, item("ideas", LibraryKind.Note, 9), item("plan", LibraryKind.File, 1)).first(FILE_KINDS))
        val nothing = found(null, item("report", LibraryKind.Saved))
        assertNull(nothing.first(FILE_KINDS))
        assertNull(lines(items = nothing).filterIsInstance<PageLine.Title>().single { it.section == ProjectSection.Files }.all)
        assertEquals(listOf(PageLine.Empty(ProjectSection.Files)), lines(items = nothing).under(ProjectSection.Files))
    }

    @Test fun aCountIsOnlySaidWhenItIsAllOfThem() {
        fun title(total: Int) = lines(ChatList(listOf(chat("a")), total, null, true)).filterIsInstance<PageLine.Title>().single { it.section == ProjectSection.Chats }
        assertEquals("See all 12", title(12).all)
        assertEquals("See all 12 chats", title(12).says)
        assertEquals("See all", title(MAX_DATA_PAGE).all)
        val page = lines(items = found(40, item("f", LibraryKind.File), item("s", LibraryKind.Saved)))
        assertEquals("See all", page.filterIsInstance<PageLine.Title>().first { it.section == ProjectSection.Artifacts }.all)
        assertTrue(lines().filterIsInstance<PageLine.Title>().all { it.all == null })
    }

    @Test fun aSavedMeetingThatIsBeingChangedIsListedOnce() {
        val all = listOf(meeting("fitter", 9), meeting("colours", 8), meeting("money", 7), meeting("keys", 6))
        val page = lines(meetings = all, ownDraft = "Colours", editing = "colours")
        assertEquals(
            listOf("meeting-fitter", "meeting-money", "meeting-keys", "own-draft"),
            page.under(ProjectSection.Meetings).map { it.key },
        )
        // It is one of them all the same.
        assertEquals("See all 4", page.filterIsInstance<PageLine.Title>().first { it.section == ProjectSection.Meetings }.all)
        assertEquals(listOf("fitter", "money", "keys"), otherMeetings(all, "colours").map { it.id })
        assertEquals(all, otherMeetings(all, null))
        // The only one there is: the section is not called empty.
        val single = lines(meetings = all.take(1), ownDraft = "Fitter", editing = "fitter")
        assertEquals(listOf("own-draft"), single.under(ProjectSection.Meetings).map { it.key })
        assertEquals("See all", single.filterIsInstance<PageLine.Title>().first { it.section == ProjectSection.Meetings }.all)
    }

    @Test fun aMeetingWithoutTasksSaysNothingOfThem() {
        assertEquals("Today", withTasks("Today", 0))
        assertEquals("Today · 1 task", withTasks("Today", 1))
        assertEquals("Today · 2 tasks", withTasks("Today", 2))
    }

    /** A name, one short word at the end, and nothing else. What the word or the icon leaves out is said aloud. */
    @Test fun everythingOnThePageIsOneLine() {
        val now = Instant.parse("2027-05-20T12:00:00Z").toEpochMilli()
        val before = Instant.parse("2027-05-12T12:00:00Z").toEpochMilli()
        fun words(line: LineWords) = listOf(line.name, line.end, line.says)
        val tiles = ChatSummary("a", "Which tiles?", false, false, before, "The matt ones, as they hide the marks", 4)
        assertEquals(listOf("Which tiles?", "12 May", "Which tiles?, 12 May"), words(chatLine(tiles, open = false, now)))
        assertEquals(listOf("Which tiles?", "Open now", "Which tiles?, Open now"), words(chatLine(tiles, open = true, now)))
        assertEquals(listOf("New chat", "Today", "New chat, pinned, Today"), words(chatLine(tiles.copy(title = "", pinned = true, updatedAtMs = now), open = false, now)))
        // Neither its tasks nor its hour.
        assertEquals(listOf("Fitter", "12 May", "Fitter, 12 May"), words(meetingLine(MeetingSummary("m", "Fitter", 1, before, now, 3), now)))
        fun work(kind: LibraryKind, detail: String) = words(workLine(LibraryItem("x", "Plan", kind, before, listOf("kitchen"), "kitchen", detail)))
        assertEquals("nothing at its end: a file here is always read", listOf("Plan", null, "Plan, file"), work(LibraryKind.File, "File"))
        assertEquals(listOf("Plan", null, "Plan, note"), work(LibraryKind.Note, "Note"))
        assertEquals(listOf("Plan", "Web page", "Plan, Web page"), work(LibraryKind.Saved, "Web page"))
        assertEquals(listOf("Plan", null, "Plan"), work(LibraryKind.Saved, ""))
        assertEquals(listOf("Plan", "4 MB", "Plan, recording, 4 MB"), work(LibraryKind.Recording, "4 MB"))
    }

    /** The list on the left has nothing to pick from while it is read, when it is empty and when nothing fits. */
    @Test fun nobodyIsSentToAnEmptyListOfProjects() {
        assertEquals(BesideProjects.Nothing, besideProjects(null, ""))
        assertEquals(BesideProjects.WhatFor, besideProjects(emptyList(), ""))
        assertEquals(BesideProjects.Nothing, besideProjects(listOf(kitchen, garden), "attic"))
        assertEquals(BesideProjects.Pick, besideProjects(listOf(kitchen, garden), " kit"))
    }

    @Test fun theChatOpenOnTheComputerIsMarked() {
        val chats = ChatList(listOf(chat("a"), chat("b"), chat("c"), chat("d")), 4, "a", true)
        fun open(current: String?) = lines(chats, openChat = current).filterIsInstance<PageLine.Chat>().filter { it.open }.map { it.chat.id }
        assertEquals(listOf("a"), open(null))
        assertEquals(listOf("b"), open("b"))
        assertEquals(emptyList<String>(), open("elsewhere"))
    }

    @Test fun whatIsSentToTheComputerIsUnchanged() {
        assertEquals(listOf("Show board", "List reminders"), BOARD_QUESTIONS.map { it.command })
        assertEquals(listOf("Show project status", "Show sources", "Show notes", "Show recordings"), PROJECT_QUESTIONS.map { it.command })
    }

    /** The computer takes these beginnings, and the person reads them in the message box. */
    @Test fun whatTheMessageBoxStartsWithSaysTask() {
        assertEquals("Add a task to ", TASK_DRAFT)
        assertEquals("Add note ", NOTE_DRAFT)
        assertEquals("Try “Add a task to call Malik tomorrow at 9am”", TASK_EXAMPLE)
    }

    @Test fun theOldTabsOpenThePageAtTheirSection() {
        val state = StudioState()
        fun section(tab: ProjectTab): ProjectSection? {
            state.open(StudioMode.Projects, kitchen, tab)
            return state.studioPage("kitchen").jump
        }
        assertEquals(ProjectSection.Artifacts, section(ProjectTab.Artifacts))
        assertEquals(ProjectSection.Meetings, section(ProjectTab.Meetings))
        assertEquals(ProjectSection.Boards, section(ProjectTab.Boards))
        // Opened by itself, a project starts at the top.
        state.open(StudioMode.Projects, kitchen)
        assertEquals(ProjectSection.entries.first(), state.studioPage("kitchen").jump)
    }

    // ---- When a second request is needed ----

    @Test fun onlyASectionThatMayJustLookEmptyIsAskedForAgain() {
        val file = item("f", LibraryKind.File)
        val saved = item("s", LibraryKind.Saved)
        assertEquals(emptyList<LibraryKind>(), kindsToAsk(page(null)))
        assertEquals(FILE_KINDS + ARTIFACT_KINDS, kindsToAsk(page(40)))
        assertEquals(ARTIFACT_KINDS, kindsToAsk(page(40, file)))
        assertEquals(FILE_KINDS, kindsToAsk(page(40, saved)))
        assertEquals(emptyList<LibraryKind>(), kindsToAsk(page(40, file, saved)))
    }

    @Test fun asksOncePerKindAndPutsTheAnswersInOrder() = runTest {
        val asked = mutableListOf<LibraryQuery>()
        val shown = mutableListOf<ProjectItems>()
        val problem = readProjectItems("kitchen", { shown += it }) { query ->
            asked += query
            ok(when (query.filter) {
                null -> page(40, item("f", LibraryKind.File, 9))
                LibraryKind.Saved -> page(null, item("s", LibraryKind.Saved, 2))
                LibraryKind.Recording -> page(null, item("r", LibraryKind.Recording, 5))
                else -> error("Not needed: ${query.filter}")
            })
        }
        assertNull(problem)
        assertEquals(listOf(LibraryQuery("kitchen"), LibraryQuery("kitchen", LibraryKind.Saved), LibraryQuery("kitchen", LibraryKind.Recording)), asked)
        assertEquals(listOf(PageLine.Loading(ProjectSection.Artifacts)), lines(items = shown.first()).under(ProjectSection.Artifacts))
        assertEquals(listOf("r", "s"), shown.last().of(ARTIFACT_KINDS).map { it.item.id })
        // Linking saved work later uses the request it came with.
        assertEquals(LibraryKind.Saved, shown.last().rows.single { it.item.id == "s" }.page.filter)
    }

    @Test fun aSectionIsCalledEmptyOnlyAfterItWasLookedThrough() = runTest {
        var last: ProjectItems? = null
        readProjectItems("kitchen", { last = it }) { ok(if (it.filter == null) page(40, item("f", LibraryKind.File)) else page(null)) }
        assertEquals(listOf(PageLine.Empty(ProjectSection.Artifacts)), lines(items = last).under(ProjectSection.Artifacts))
        readProjectItems("kitchen", { last = it }) {
            if (it.filter == null) ok(page(40, item("f", LibraryKind.File))) else fail(ErrorCode.Unreachable, "No answer.")
        }
        assertEquals("No answer.", last!!.problem)
        assertEquals(listOf(PageLine.Failed(ProjectSection.Artifacts, false)), lines(items = last).under(ProjectSection.Artifacts))
    }

    @Test fun rowsStayWhenTheyCannotBeReadAgain() = runTest {
        val state = ProjectPageState("kitchen")
        state.readItems { ok(page(null, item("f", LibraryKind.File))) }
        state.readChats { ok(ChatList(listOf(chat("a")), 1, null, true)) }
        state.readItems { fail(ErrorCode.Unreachable, "No answer.") }
        state.readChats { fail(ErrorCode.Unreachable, "No answer.") }
        assertEquals("f", state.items!!.rows.single().item.id)
        assertEquals("a", state.chats!!.chats.single().id)
        assertEquals("No answer.", state.itemsProblem)
        assertEquals("No answer.", state.chatsProblem)
        assertFalse(state.reading)
        state.readItems { ok(page(null)) }
        assertNull(state.itemsProblem)
        assertTrue(state.items!!.rows.isEmpty())
    }

    @Test fun aReadThatWasGivenUpReportsNothing() = runTest {
        val state = ProjectPageState("kitchen")
        // The store answers a cancelled wait for the connection with "Reconnect…".
        suspend fun givenUp() = try {
            awaitCancellation()
        } catch (_: CancellationException) {
            fail(ErrorCode.Unreachable, "Reconnect.")
        }
        val reads = listOf(launch { state.readChats { givenUp() } }, launch { state.readItems { givenUp() } })
        yield()
        assertTrue(state.reading)
        reads.forEach { it.cancelAndJoin() }
        assertNull(state.chatsProblem)
        assertNull(state.itemsProblem)
        assertFalse(state.reading)
    }

    @Test fun aSectionLeftHalfReadNeverWaitsForever() = runTest {
        val state = ProjectPageState("kitchen")
        fun artifacts() = lines(items = state.items, itemsFailed = state.itemsProblem != null).under(ProjectSection.Artifacts)
        val first = page(40, item("f", LibraryKind.File))
        val given = launch { state.readItems { if (it.filter == null) ok(first) else awaitCancellation() } }
        yield()
        given.cancelAndJoin()
        assertEquals(listOf(PageLine.Loading(ProjectSection.Artifacts)), artifacts())
        assertFalse(state.itemsComplete)
        // The list cannot be read again: the reason stands above, over the rows that are left.
        state.readItems { fail(ErrorCode.Unreachable, "No answer.") }
        assertEquals(listOf(PageLine.Failed(ProjectSection.Artifacts, saidAbove = true)), artifacts())
        assertEquals("f", state.items!!.rows.single().item.id)
        // The list can be read, the section's own kinds cannot.
        state.readItems { if (it.filter == null) ok(first) else fail(ErrorCode.Unreachable, "No answer.") }
        assertEquals(listOf(PageLine.Failed(ProjectSection.Artifacts, saidAbove = false)), artifacts())
        state.readItems { ok(if (it.filter == null) first else page(null)) }
        assertEquals(listOf(PageLine.Empty(ProjectSection.Artifacts)), artifacts())
        assertTrue(state.itemsComplete)
        // From here on complete rows stay until the next complete answer.
        state.readItems { if (it.filter == null) ok(page(40, item("new", LibraryKind.File))) else fail(ErrorCode.Unreachable, "No answer.") }
        assertEquals("f", state.items!!.rows.single().item.id)
        assertEquals("No answer.", state.itemsProblem)
    }

    @Test fun oneReasonForEverythingIsSaidOnce() {
        val failed = PagePart(false, "No answer.")
        assertTrue(nothingRead(listOf(failed, failed)))
        assertEquals("No answer.", pageProblem(listOf(failed, failed)))
        // One section alone says it in its own place, unless rows of it are still shown.
        assertNull(pageProblem(listOf(PagePart(true, null), failed)))
        assertEquals("Old rows.", pageProblem(listOf(PagePart(true, "Old rows."), PagePart(true, null))))
    }

    // ---- One project at a time ----

    @Test fun searchesAndTheTypeStayInTheirProject() {
        val state = StudioState()
        state.choose(kitchen)
        val first = state.studioPage("kitchen").apply {
            chatSearch = "tiles"
            librarySearch = "quote"
            filter = LibraryKind.File
        }
        // Back to the list and into the same project: as it was left.
        state.toProjects()
        state.choose(kitchen)
        assertSame(first, state.studioPage("kitchen"))
        assertEquals("tiles", state.studioPage("kitchen").chatSearch)
        // Another project starts clean, and so does the first one after it.
        for (project in listOf("garden", "kitchen")) {
            val page = state.studioPage(project)
            assertNotSame(first, page)
            assertEquals("", page.chatSearch)
            assertEquals("", page.librarySearch)
            assertNull(page.filter)
        }
    }

    @Test fun theChatsProjectAndTheOpenedOneDoNotDisturbEachOther() {
        val state = StudioState()
        val opened = state.studioPage("kitchen").apply { chatSearch = "tiles" }
        val beside = state.chatPage("garden").apply { chatSearch = "roses" }
        assertSame(opened, state.studioPage("kitchen"))
        assertSame(beside, state.chatPage("garden"))
        assertSame(beside, state.studioPage("garden"))
    }

    @Test fun leavingClearsWhatWasTypedAndKeepsWhatWasRead() = runTest {
        val state = StudioState()
        state.open(StudioMode.Projects, kitchen)
        val page = state.studioPage("kitchen")
        page.readChats { ok(ChatList(listOf(chat("a")), 1, null, true)) }
        page.chatSearch = "tiles"
        page.openList(ProjectDetail.Chats)
        state.reset()
        assertNull(state.active)
        assertEquals("", page.chatSearch)
        assertEquals(ProjectDetail.Page, page.showing(null))
        assertEquals("a", page.chats!!.chats.single().id)
    }

    @Test fun backGoesToTheListAThingWasChosenIn() {
        val page = ProjectPageState("kitchen")
        val work = SelectedWork(item("f", LibraryKind.File), LibraryQuery("kitchen"))
        page.openLibrary(LibraryKind.File)
        page.openWork(work, overList = true)
        assertEquals(ProjectDetail.Work, page.showing(null))
        page.close(ProjectDetail.Work)
        assertEquals(ProjectDetail.Library, page.showing(null))
        page.close(ProjectDetail.Library)
        assertEquals(ProjectDetail.Page, page.showing(null))
        page.openWork(work, overList = false)
        page.readerOffsets = listOf(0L, 900L)
        // Tapped again: the part that is being read stays.
        page.openWork(work, overList = false)
        assertEquals(listOf(0L, 900L), page.readerOffsets)
        page.close(ProjectDetail.Work)
        assertEquals(ProjectDetail.Page, page.showing(null))
    }

    // ---- Between a project and its chats ----

    @Test fun backFromAChatShowsThePageAsItWasLeft() {
        val state = StudioState()
        state.open(StudioMode.Projects, kitchen)
        state.studioPage("kitchen").run {
            openList(ProjectDetail.Chats)
            chatSearch = "worktop"
        }
        state.toChat(kitchen)
        // Chat stands on its own: nothing of the project is open beside it.
        assertNull(state.active)
        assertEquals(ProjectDetail.Page, state.chatPage("kitchen").showing(null))
        assertEquals("", state.chatPage("kitchen").chatSearch)
        assertEquals(kitchen, state.chatFrom)
        state.backToPage()
        assertEquals(StudioMode.Projects, state.active)
        assertEquals(kitchen, state.selectedProject)
        assertEquals(ProjectDetail.Chats, state.studioPage("kitchen").showing(null))
        assertEquals("worktop", state.studioPage("kitchen").chatSearch)
        // Once. From here Back leads to the projects.
        assertNull(state.chatFrom)
        assertFalse(state.fromChat)
    }

    /** The bar over the chat opened the same page at another part in between. */
    @Test fun backFromAChatKeepsHowFarThePageWasScrolled() {
        val state = StudioState()
        state.open(StudioMode.Projects, kitchen)
        val page = state.studioPage("kitchen")
        page.jump = null
        page.scroll.requestScrollToItem(4, 12)
        state.toChat(kitchen)
        state.openFromChat(kitchen, ProjectTab.Meetings)
        page.scroll.requestScrollToItem(9)
        state.backToChat()
        state.backToPage()
        assertEquals(4 to 12, page.scroll.run { firstVisibleItemIndex to firstVisibleItemScrollOffset })
        assertNull(page.jump)
    }

    @Test fun backFromAPageOfTheBarLeadsToTheChatAndFromThereToWhereThatCameFrom() {
        val state = StudioState()
        state.open(StudioMode.Projects, kitchen)
        state.toChat(kitchen)
        state.openFromChat(kitchen, ProjectTab.Meetings)
        assertTrue(state.fromChat)
        assertEquals(kitchen, state.selectedProject)
        assertEquals(ProjectSection.Meetings, state.studioPage("kitchen").jump)
        state.backToChat()
        assertNull(state.active)
        assertFalse(state.fromChat)
        assertEquals(kitchen, state.chatFrom)
        state.backToPage()
        assertEquals(kitchen, state.selectedProject)
    }

    @Test fun aProjectOpenedFromKnowledgeLeadsBackThereAndStartsAtItsTop() {
        val state = StudioState()
        state.openFromKnowledge(garden)
        assertTrue(state.fromKnowledge)
        assertEquals(garden, state.selectedProject)
        assertNull(state.studioPage("garden").jump)
        state.toProjects()
        assertFalse(state.fromKnowledge)
        state.openFromKnowledge(garden)
        state.openFromChat(kitchen, ProjectTab.Boards)
        assertFalse("the last way counts", state.fromKnowledge)
        state.openFromKnowledge(garden)
        state.reset()
        assertFalse(state.fromKnowledge)
    }

    @Test fun whoeverGoesSomewhereThemselvesIsNotLedBack() {
        val state = StudioState()
        state.open(StudioMode.Projects, kitchen)
        state.toChat(kitchen)
        state.forgetWay()
        assertNull(state.chatFrom)
        state.openFromChat(garden, ProjectTab.Boards)
        state.toProjects()
        assertFalse(state.fromChat)
        state.openFromChat(garden, ProjectTab.Boards)
        state.toDraft(NotebookState(projectName = "Kitchen", draft = MeetingDraft("kitchen", "m", 0, "Visit", "")))
        assertFalse(state.fromChat)
        state.openFromChat(garden, ProjectTab.Boards)
        state.reset()
        assertFalse(state.fromChat)
        assertNull(state.chatFrom)
    }

    @Test fun aMeetingThatWasClosedMeanwhileIsNotOpenedAgainByBack() {
        val page = ProjectPageState("kitchen")
        page.openMeeting("m", overList = false, opening = false)
        page.goToChat()
        page.leave()
        page.comeBack(draft = null)
        assertEquals(ProjectDetail.Page, page.showing(null))
        assertNull(page.meeting)
        page.openMeeting("m", overList = false, opening = false)
        page.goToChat()
        page.leave()
        page.comeBack(draft = "m")
        assertEquals(ProjectDetail.Meeting, page.showing("m"))
    }

    // ---- What is said above the page ----

    @Test fun aNoticeIsBroughtIntoViewOnlyWhenItSaysSomethingNew() {
        val page = ProjectPageState("kitchen")
        assertFalse(page.news(emptyList()))
        assertTrue(page.news(listOf("Your computer is away.")))
        assertFalse(page.news(listOf("Your computer is away.")))
        assertTrue(page.news(listOf("Your computer is away.", "“Visit”: not saved.")))
        assertFalse(page.news(listOf("“Visit”: not saved.")))
        // Gone and there again is new.
        assertFalse(page.news(emptyList()))
        assertTrue(page.news(listOf("Your computer is away.")))
    }

    /** The two pictures where the button under the words was not to be seen: 592 by 800 and 320 by 568, both at 200%. */
    @Test fun aNoticeScrollsWithThePageWhereItWouldFillIt() {
        assertFalse(newsStays(690.dp, 2f))
        assertFalse(newsStays(440.dp, 2f))
        assertFalse(newsStays(440.dp, 1f))
        assertTrue(newsStays(620.dp, 1f))
        // Where it stands still, the header above it does too.
        for (scale in listOf(1f, 1.3f, 2f)) for (height in 100..1200 step 10) {
            if (newsStays(height.dp, scale)) assertTrue(fixedParts(height.dp, scale).top)
        }
    }

    @Test fun aChangeIsSaidWhereverThePersonIs() {
        val page = ProjectPageState("kitchen")
        val saved = item("s", LibraryKind.Saved)
        page.openWork(SelectedWork(saved, LibraryQuery("kitchen")), overList = false)
        page.changed(saved, "Removed from Kitchen.")
        assertEquals(ProjectDetail.Page, page.showing(null))
        assertEquals("Removed from Kitchen.", page.notice!!.text)
        assertEquals(1, page.refresh)
        page.openList(ProjectDetail.Meetings)
        assertEquals("Removed from Kitchen.", page.notice!!.text)
    }

    @Test fun aLateAnswerAboutOneItemDoesNotCloseAnother() {
        val saved = item("s", LibraryKind.Saved)
        val other = SelectedWork(item("other", LibraryKind.Saved), LibraryQuery("kitchen"))
        val page = ProjectPageState("kitchen")
        page.openWork(other, overList = false)
        page.changed(saved, "Added to Garden.")
        assertEquals(other, page.work)
        assertEquals("Added to Garden.", page.notice!!.text)
        val state = StudioState()
        state.selectWork(other)
        state.libraryChanged(saved, "Added to Garden.")
        assertEquals(other, state.selectedWork)
        state.libraryChanged(other.item, "Added to Garden.")
        assertNull(state.selectedWork)
        assertEquals(2, state.libraryRefresh)
    }

    // ---- The meeting draft ----

    private val dirty = NotebookState(
        list = MeetingList("kitchen", "Kitchen", emptyList()), draft = MeetingDraft("kitchen", "visit", 0, "Site visit", ""),
    )

    @Test fun aDraftIsNamedAsTheProjectItBelongsTo() {
        assertTrue(dirty.unsaved)
        assertFalse(dirty.otherDraft("kitchen"))
        assertTrue(dirty.otherDraft("garden"))
        assertEquals("You have an unsaved meeting in Kitchen.", otherDraftWords(dirty.shownProject))
        assertEquals(listOf(PageLine.OtherDraft), lines(meetings = null, otherDraft = true).under(ProjectSection.Meetings))
        assertEquals(listOf(PageLine.OwnDraft("Site visit")), lines(ownDraft = "Site visit").under(ProjectSection.Meetings))
        // An empty new meeting holds nothing to lose.
        assertFalse(dirty.copy(draft = MeetingDraft("kitchen", "visit", 0, "", "")).unsaved)
    }

    @Test fun goingToTheDraftOpensItsProject() {
        val state = StudioState()
        state.open(StudioMode.Projects, garden)
        state.toDraft(dirty)
        assertEquals("kitchen", state.selectedProject!!.id)
        assertEquals("Kitchen", state.selectedProject!!.name)
        assertEquals(ProjectDetail.Meeting, state.studioPage("kitchen").showing("visit"))
        // Once that meeting is put away, nothing is left open.
        assertEquals(ProjectDetail.Page, state.studioPage("kitchen").showing(null))
    }

    @Test fun wordsKeptForLaterAreARowOfTheirProjectOnly() {
        assertEquals("Site visit", dirty.ownDraft("kitchen"))
        assertNull(dirty.ownDraft("garden"))
        assertEquals("New meeting", dirty.copy(draft = MeetingDraft("kitchen", "visit", 0, " ", "Measured.")).ownDraft("kitchen"))
        assertNull(dirty.copy(draft = MeetingDraft("kitchen", "visit", 0, "", "")).ownDraft("kitchen"))
        val page = ProjectPageState("kitchen")
        page.openList(ProjectDetail.Meetings)
        page.openMeeting("visit", overList = true, opening = false)
        page.closeMeeting()
        assertEquals(ProjectDetail.Meetings, page.showing("visit"))
    }

    @Test fun anotherProjectsDraftIsNotLeftOpenUnderThisOne() {
        // Opened beside a chat in Garden, then Garden is opened in Projects.
        val page = ProjectPageState("garden")
        page.openMeeting("visit", overList = false, opening = false)
        page.closeOthersMeeting(dirty)
        assertEquals(ProjectDetail.Page, page.showing("visit"))
        val own = ProjectPageState("kitchen")
        own.openMeeting("visit", overList = false, opening = false)
        own.closeOthersMeeting(dirty)
        assertEquals(ProjectDetail.Meeting, own.showing("visit"))
    }

    @Test fun theNotebookIsPutAwayUnlessAMeetingIsOpenOrOnItsWay() {
        val page = ProjectPageState("kitchen")
        assertFalse(page.usesNotebook(null))
        assertFalse(page.usesNotebook("visit"))
        page.openMeeting("visit", overList = false, opening = true)
        assertTrue(page.usesNotebook(null))
        page.openMeeting("visit", overList = false, opening = false)
        assertTrue(page.usesNotebook("visit"))
        // Closed under More since: only the list is left in the notebook.
        assertFalse(page.usesNotebook(null))
    }

    @Test fun meetingsAreAskedForOnceAndNeverOverADraft() {
        val list = MeetingList("kitchen", "Kitchen", emptyList())
        assertTrue(meetingsNeeded(NotebookState(), "kitchen"))
        assertFalse(meetingsNeeded(NotebookState(busy = true), "kitchen"))
        assertFalse(meetingsNeeded(NotebookState(error = "No answer."), "kitchen"))
        assertFalse(meetingsNeeded(NotebookState(list = list), "kitchen"))
        assertTrue(meetingsNeeded(NotebookState(list = list), "garden"))
        assertFalse(meetingsNeeded(dirty, "garden"))
    }

    @Test fun anErrorOrAnswerAboutAMeetingFollowsThePerson() {
        assertNull(hiddenMeeting(dirty, "kitchen", onScreen = false))
        val failed = dirty.copy(error = "Could not save.")
        assertNull(hiddenMeeting(failed, "kitchen", onScreen = true))
        assertNull(hiddenMeeting(failed, "garden", onScreen = false))
        assertEquals(MeetingWords(Tone.Danger, "“Site visit”: Could not save.", opens = true), hiddenMeeting(failed, "kitchen", onScreen = false))
        val empty = NotebookState(list = dirty.list, draft = MeetingDraft("kitchen", "visit", 0, "", ""), confirmation = "Meeting saved.")
        assertEquals(MeetingWords(Tone.Success, "“New meeting”: Meeting saved.", opens = false), hiddenMeeting(empty, "kitchen", onScreen = false))
    }

    /** The test computer knows Kitchen. This adds a second, empty project. */
    private val computer = MeetingComputer()
    private val desktop = FakeDesktop().apply {
        onRead = { query ->
            if (query.textField("kind") == "meetings" && query.textField("project") == "garden") buildJsonObject {
                put("project", "garden")
                put("name", "Garden")
                put("meetings", JsonArray(emptyList()))
            } else computer.answer(query)
        }
    }
    private val client = desktop.client()

    @Test fun anotherMeetingOrProjectNeverReplacesUnsavedWords() = runTest {
        val book = MeetingNotebook(this) { client }
        book.openMeeting(kitchen, NEW_MEETING) { true }
        book.edit("Site visit", "Measured.")
        val draft = book.state.value.draft
        book.showMeetings(garden)
        book.reloadMeetings(garden, shown = false)
        book.reloadMeetings(kitchen, shown = false)
        book.openMeeting(garden, NEW_MEETING) { true }
        book.openMeeting(kitchen, NEW_MEETING) { true }
        book.putAway()
        assertEquals(draft, book.state.value.draft)
        assertTrue(book.state.value.unsaved)
        assertTrue(computer.writes.isEmpty())
    }

    @Test fun aSavedMeetingMakesWayAndOpensAgain() = runTest {
        val book = MeetingNotebook(this) { client }
        book.openMeeting(kitchen, NEW_MEETING) { true }
        book.edit("Site visit", "Measured.")
        book.save()
        book.state.first { !it.busy }
        val id = book.state.value.draft!!.id
        book.openMeeting(garden, NEW_MEETING) { true }
        assertEquals("garden", book.state.value.draft!!.project)
        val page = ProjectPageState("kitchen")
        page.openMeeting(id, overList = true, opening = true)
        assertEquals(ProjectDetail.Meeting, page.showing(null))
        book.openMeeting(kitchen, id) { page.meeting == id }
        page.meetingArrived(id, book.state.value)
        assertEquals("Site visit", book.state.value.draft!!.title)
        assertEquals(ProjectDetail.Meeting, page.showing(book.state.value.draft?.id))
        assertEquals(1, computer.writes.size)
        book.putAway()
        assertNull(book.state.value.draft)
        assertFalse(book.state.value.open)
    }

    @Test fun aMeetingStillBeingSavedIsNotPutAway() = runTest {
        val book = MeetingNotebook(this) { client }
        book.openMeeting(kitchen, NEW_MEETING) { true }
        book.edit("Site visit", "Action: Call Malik", addActions = false)
        book.save()
        book.state.first { !it.busy }
        // Every word is saved. The tasks are on their way, and the answer may be that they were not added.
        book.edit(addActions = true)
        book.save()
        assertFalse(book.state.value.unsaved)
        book.putAway()
        assertEquals("Site visit", book.state.value.draft!!.title)
        book.state.first { !it.busy }
        assertEquals("Saved and added 1 task to the board.", book.state.value.confirmation)
        book.putAway()
        assertNull(book.state.value.draft)
    }

    /** `/help` in the chat: what RemoteScreen does before it shows the page in More. */
    @Test fun aPageOpenedByACommandIsNotHiddenByAMeetingKeptForLater() = runTest {
        val book = MeetingNotebook(this) { client }
        val state = StudioState(book)
        state.open(StudioMode.Projects, kitchen)
        val page = state.studioPage("kitchen")
        page.openMeeting(NEW_MEETING, overList = false, opening = true)
        book.openMeeting(kitchen, NEW_MEETING) { true }
        page.meetingArrived(NEW_MEETING, book.state.value)
        book.edit("Site visit", "Measured.")
        val draft = book.state.value.draft!!
        assertEquals(ProjectDetail.Meeting, page.showing(draft.id))
        // Keep for later. More never had the notebook open, so nothing stands in place of its list.
        page.closeMeeting()
        book.putAway()
        assertFalse(book.state.value.open)
        state.reset()
        assertFalse(book.state.value.open)
        assertNull(state.active)
        assertEquals("Site visit", book.state.value.ownDraft("kitchen"))
        // Its project still leads to it.
        state.toDraft(book.state.value)
        assertEquals(ProjectDetail.Meeting, state.studioPage("kitchen").showing(draft.id))
        // More does too, and there a command puts it away again.
        book.open()
        assertTrue(book.state.value.open)
        assertEquals(draft, book.state.value.draft)
        state.reset()
        assertFalse(book.state.value.open)
        assertEquals(draft, book.state.value.draft)
    }

    @Test fun leavingTheChatKeepsAnOpenMeetingWithoutShowingItInMore() = runTest {
        val book = MeetingNotebook(this) { client }
        val page = ProjectPageState("kitchen")
        // Only the list was read.
        book.showMeetings(kitchen)
        book.state.first { !it.busy }
        book.leaveChatPage(page)
        assertEquals(NotebookState(), book.state.value)
        // A meeting is open: More shows its list, and the chat finds the meeting again.
        page.openMeeting(NEW_MEETING, overList = false, opening = true)
        book.openMeeting(kitchen, NEW_MEETING) { true }
        page.meetingArrived(NEW_MEETING, book.state.value)
        book.edit("Site visit", "Measured.")
        book.save()
        book.state.first { !it.busy }
        book.leaveChatPage(page)
        assertFalse(book.state.value.open)
        assertEquals(ProjectDetail.Meeting, page.showing(book.state.value.draft?.id))
        // Opened in More, it is still open there after a look at the chat, where it only is a row.
        book.edit(notes = "Measured again.")
        page.closeMeeting()
        book.open()
        book.reloadMeetings(kitchen, shown = false)
        book.leaveChatPage(page)
        assertTrue(book.state.value.open)
        assertEquals("Measured again.", book.state.value.draft!!.notes)
    }

    @Test fun aReasonAboutTheUnsavedMeetingIsNotSaidOfAnotherOne() {
        val page = ProjectPageState("kitchen")
        page.openMeeting("other", overList = true, opening = true)
        val failed = dirty.copy(error = "Could not save.")
        page.meetingArrived("other", failed)
        assertNull(page.meetingProblem)
        assertNull(page.notice)
        assertEquals(ProjectDetail.Page, page.showing("visit"))
        assertEquals("“Site visit”: Could not save.", hiddenMeeting(failed, "kitchen", onScreen = false)!!.text)
    }

    @Test fun aMeetingIsNotStartedInAProjectThatTookTheNotebookMeanwhile() = runTest {
        for (id in listOf(NEW_MEETING, "visit")) {
            val book = MeetingNotebook(this) { client }
            val page = ProjectPageState("kitchen")
            page.openMeeting(id, overList = false, opening = true)
            val opening = launch {
                book.openMeeting(kitchen, id) { page.openingMeeting }
                page.meetingArrived(id, book.state.value)
            }
            book.state.first { it.busy }
            book.showMeetings(garden)
            opening.join()
            assertEquals("garden", book.state.value.list!!.project)
            assertNull(book.state.value.draft)
            assertEquals(ProjectDetail.Page, page.showing(null))
            // Garden's list says nothing about Kitchen's meetings.
            assertNull(page.notice)
        }
    }

    @Test fun aMeetingThatDoesNotOpenSaysWhy() = runTest {
        val book = MeetingNotebook(this) { null }
        val page = ProjectPageState("kitchen")
        page.openMeeting("visit", overList = false, opening = true)
        book.openMeeting(kitchen, "visit") { true }
        page.meetingArrived("visit", book.state.value)
        assertEquals(ProjectDetail.Meeting, page.showing(null))
        assertEquals("Reconnect to your computer and try again.", page.meetingProblem)
        page.close(ProjectDetail.Meeting)
        assertNull(page.meetingProblem)
        // Another choice was made meanwhile: an answer that comes late changes nothing.
        page.openMeeting("other", overList = false, opening = true)
        page.meetingArrived("visit", book.state.value)
        assertTrue(page.openingMeeting)
    }

    // ---- Words and room ----

    @Test fun daysAreSaidPlainly() {
        fun at(text: String) = Instant.parse(text).toEpochMilli()
        val now = at("2026-12-30T10:00:00Z")
        fun words(text: String) = dayWords(at(text), now, ZoneOffset.UTC, Locale.UK)
        assertEquals("Today", words("2026-12-30T00:01:00Z"))
        assertEquals("Yesterday", words("2026-12-29T23:59:00Z"))
        assertEquals("28 Dec", words("2026-12-28T23:59:00Z"))
        assertEquals("28 Dec 2025", words("2025-12-28T23:59:00Z"))
        // The computer's clock may be a little ahead.
        assertEquals("Today", words("2026-12-31T00:01:00Z"))
        assertNull(dayWords(0, now, ZoneOffset.UTC, Locale.UK))
    }

    @Test fun theGapFallsInTheMiddleOfAnUnfoldedPhone() {
        // The window, less the tabs at the side and 16 dp at either edge.
        for (window in listOf(700f, 800f, 840f)) {
            val list = projectListWidth((window - 88f - 32f).dp).value
            assertEquals(window / 2, 16f + 88f + list + PROJECT_GUTTER.value / 2, 0.5f)
        }
        assertEquals(360f, projectListWidth(1280.dp).value, 0f)
        assertTrue(projectListWidth(PROJECT_SPLIT_WIDTH) + PROJECT_GUTTER < PROJECT_SPLIT_WIDTH / 2)
    }

    @Test fun rowsKeepTheirRoomWhenThereIsLittleHeight() {
        // A phone held upright, one on its side, and the same with text twice as large.
        assertEquals(FixedParts(top = true, bottom = true), fixedParts(408.dp, 1f))
        assertEquals(FixedParts(top = false, bottom = true), fixedParts(232.dp, 1f))
        assertEquals(FixedParts(top = false, bottom = true), fixedParts(362.dp, 2f))
        assertEquals(FixedParts(top = false, bottom = false), fixedParts(190.dp, 2f))
    }
}
