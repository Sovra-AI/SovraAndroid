/*
 * What a project's page shows, worked out without drawing anything: which item belongs in which
 * section, what still has to be asked before a section is called empty, what is open over the
 * page, and what to say about a meeting draft that is not saved.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.MeetingNotebook
import ai.sovra.remote.data.Notice
import ai.sovra.remote.data.NotebookState
import ai.sovra.remote.data.OpeningTask
import ai.sovra.remote.data.TaskBookState
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.BoardSummary
import ai.sovra.remote.protocol.ChatList
import ai.sovra.remote.protocol.ChatSummary
import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.LibraryKind
import ai.sovra.remote.protocol.LibraryPage
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.LibraryQuery
import ai.sovra.remote.protocol.MAX_DATA_PAGE
import ai.sovra.remote.protocol.MeetingSummary
import ai.sovra.remote.protocol.Outcome
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

/** The parts of a project's page, in the order they are shown. Every one is always there. */
internal enum class ProjectSection(val title: String) {
    Boards("Boards"),
    Chats("Chats"),
    Files("Files and notes"),
    Meetings("Meetings"),
    Artifacts("Artifacts"),
    Ask("Ask about this project"),
}

/** Where a project's page starts when another screen opens it. */
internal enum class ProjectTab(val section: ProjectSection) {
    /** The first part, so this is the top of the page. */
    Boards(ProjectSection.Boards),
    Meetings(ProjectSection.Meetings),
    Artifacts(ProjectSection.Artifacts),
}

/** What is open over the page, or beside it on a wide screen. */
internal enum class ProjectDetail { Page, Chats, Library, Meetings, Boards, Work, Meeting, Task, BoardName }

/** How many of its newest things a section shows. */
internal const val NEWEST = 3

internal val FILE_KINDS = listOf(LibraryKind.File, LibraryKind.Folder, LibraryKind.Note)
internal val ARTIFACT_KINDS = listOf(LibraryKind.Saved, LibraryKind.Recording)

/** What a person reads, and the words that are sent for it. The words sent never change. */
internal data class ProjectQuestion(val label: String, val command: String)

private val REMINDERS = ProjectQuestion("Show reminders", "List reminders")
internal val BOARD_QUESTIONS = listOf(ProjectQuestion("Show the boards", "Show board"), REMINDERS)
internal val PROJECT_QUESTIONS = listOf(
    ProjectQuestion("Project status", "Show project status"),
    ProjectQuestion("Files and notes", "Show sources"),
    ProjectQuestion("Notes", "Show notes"),
    ProjectQuestion("Recordings", "Show recordings"),
)
internal const val TASK_DRAFT = "Add a task to "
/** Shown in Chat once a project is chosen after `@`. */
internal const val TASK_EXAMPLE = "Try “${TASK_DRAFT}call Malik tomorrow at 9am”"
internal const val NOTE_DRAFT = "Add note "

// ---------------------------------------------------------------------------------------
// The project's saved things
// ---------------------------------------------------------------------------------------

internal data class SelectedWork(val item: LibraryItem, val page: LibraryQuery)

/**
 * The project's files, notes, saved work and recordings as far as they are known.
 *
 * @property unread kinds that nothing was found of while there was more to look through. They
 * are not known to be missing.
 * @property problem why the kinds in [unread] could not be asked for.
 */
internal data class ProjectItems(
    val projects: List<LibraryProject>,
    val rows: List<SelectedWork>,
    val notice: String? = null,
    val unread: List<LibraryKind> = emptyList(),
    val problem: String? = null,
) {
    fun of(kinds: List<LibraryKind>): List<SelectedWork> = rows.filter { it.item.kind in kinds }.sortedByDescending { it.item.updated }

    /** Where **See all** of [kinds] starts: the first of them that exists here. The others are its tabs. */
    fun first(kinds: List<LibraryKind>): LibraryKind? = kinds.firstOrNull { kind -> rows.any { it.item.kind == kind } }
}

/**
 * The first answer holds the newest things of every kind together. While there is more, a section
 * it has nothing for may only look empty, so that section's kinds are asked for by themselves.
 */
internal fun kindsToAsk(first: LibraryPage): List<LibraryKind> =
    if (first.next == null) emptyList()
    else listOf(FILE_KINDS, ARTIFACT_KINDS).filter { kinds -> first.items.none { it.kind in kinds } }.flatten()

/**
 * Reads what the project holds: once for everything, then once for each kind of [kindsToAsk],
 * as the computer filters by a single kind. Tells [show] after every answer.
 *
 * @return why nothing could be read, or null.
 */
internal suspend fun readProjectItems(
    project: String,
    show: (ProjectItems) -> Unit,
    ask: suspend (LibraryQuery) -> Outcome<LibraryPage>,
): String? {
    val everything = LibraryQuery(project)
    val first = when (val reply = ask(everything)) {
        is Outcome.Ok -> reply.value
        is Outcome.Failed -> return reply.message
    }
    var known = ProjectItems(first.projects, first.items.map { SelectedWork(it, everything) }, first.notice, kindsToAsk(first))
    show(known)
    for (kind in known.unread) {
        val query = everything.copy(filter = kind)
        when (val reply = ask(query)) {
            is Outcome.Ok -> {
                known = known.copy(
                    projects = reply.value.projects,
                    rows = known.rows + reply.value.items.map { SelectedWork(it, query) },
                    notice = known.notice ?: reply.value.notice,
                    unread = known.unread - kind,
                )
                show(known)
            }
            is Outcome.Failed -> {
                show(known.copy(problem = reply.message))
                return null
            }
        }
    }
    return null
}

/**
 * A thing on the project's page stands on one line.
 *
 * @property end the little that is worth knowing before it is opened, at the end of the line.
 * @property says the same for a screen reader, with what only the icon shows.
 */
internal data class LineWords(val name: String, val end: String?, val says: String)

private fun lineWords(name: String, end: String?, vararg aloud: String?) =
    LineWords(name, end, listOfNotNull(name, *aloud, end).joinToString(", "))

internal fun chatLine(chat: ChatSummary, open: Boolean, nowMs: Long): LineWords =
    lineWords(chat.title.ifBlank { "New chat" }, if (open) "Open now" else dayWords(chat.updatedAtMs, nowMs), "pinned".takeIf { chat.pinned })

/** The day it was held. */
internal fun meetingLine(meeting: MeetingSummary, nowMs: Long): LineWords = lineWords(meeting.title, dayWords(meeting.created, nowMs))

internal fun workLine(item: LibraryItem): LineWords {
    val name = item.title.ifBlank { item.kind.label }
    return when (item.kind) {
        // How large it is.
        LibraryKind.Recording -> lineWords(name, item.detail.ifBlank { null }, "recording")
        // What it is, such as a document. The full list has its day as well.
        LibraryKind.Saved, LibraryKind.Meeting -> lineWords(name, item.detail.ifBlank { null })
        // A file or a note carries the time its project changed, not its own, and the computer does not say here how it is read.
        LibraryKind.File, LibraryKind.Folder, LibraryKind.Note -> lineWords(name, null, item.kind.name.lowercase())
    }
}

/** The tasks a meeting put on a board, after its [day]. A meeting without any says nothing of them. */
internal fun withTasks(day: String?, tasks: Int): String =
    listOfNotNull(day, counted(tasks, "task").takeIf { tasks > 0 }).joinToString(" · ")

/** The [meetings] that have a row of their own. The one being edited is there already, as not saved yet. */
internal fun otherMeetings(meetings: List<MeetingSummary>, editing: String?): List<MeetingSummary> =
    if (editing == null) meetings else meetings.filterNot { it.id == editing }

internal fun counted(count: Int, what: String) = if (count == 1) "1 $what" else "$count ${what}s"

// ---------------------------------------------------------------------------------------
// The page, line by line
// ---------------------------------------------------------------------------------------

internal sealed interface PageLine {
    val key: String

    /** @property all the words of the button that shows everything, null without one. @property says the same for a screen reader. */
    data class Title(val section: ProjectSection, val all: String? = null, val says: String? = null) : PageLine {
        override val key get() = "title-${section.name}"
    }
    data class Chat(val chat: ChatSummary, val open: Boolean) : PageLine {
        override val key get() = "chat-${chat.id}"
    }
    data class Work(val work: SelectedWork) : PageLine {
        override val key get() = "work-${work.item.kind.wire}-${work.item.id}-${work.item.origin}"
    }
    data class Meeting(val meeting: MeetingSummary) : PageLine {
        override val key get() = "meeting-${meeting.id}"
    }
    data class Board(val board: ListedBoard) : PageLine {
        override val key get() = "board-${board.id}"
    }
    /** What a board is, for somebody who never had one. */
    data object FirstBoard : PageLine {
        override val key get() = "first-board"
    }
    /** @property most how many boards a project can have, when it has them all. Null while there is room. */
    data class NewBoard(val most: Int?) : PageLine {
        override val key get() = "new-board"
    }
    /** The task of this project that is not saved yet. */
    data class OwnTask(val title: String) : PageLine {
        override val key get() = "own-task"
    }
    /** The name of a board, new or not, that is not saved yet. */
    data class OwnBoard(val title: String) : PageLine {
        override val key get() = "own-board"
    }
    data class Question(val section: ProjectSection, val question: ProjectQuestion) : PageLine {
        override val key get() = "question-${question.command}"
    }
    /** Who answers the questions of this section, and where. Said once above them. */
    data class Answers(val section: ProjectSection) : PageLine {
        override val key get() = "answers-${section.name}"
    }
    /** Looked for, and there is nothing. */
    data class Empty(val section: ProjectSection) : PageLine {
        override val key get() = "empty-${section.name}"
    }
    data class Loading(val section: ProjectSection) : PageLine {
        override val key get() = "loading-${section.name}"
    }
    /** @property saidAbove the reason stands once above the page, as it stopped every section. */
    data class Failed(val section: ProjectSection, val saidAbove: Boolean) : PageLine {
        override val key get() = "failed-${section.name}"
    }
    /** This project's own meeting draft, which is not saved yet. */
    data class OwnDraft(val title: String) : PageLine {
        override val key get() = "own-draft"
    }
    /** What the computer wants said about the list, such as a recording it could not read. */
    data class Told(val words: String) : PageLine {
        override val key get() = "told"
    }
    /** Another project's meeting draft stands in the way of this project's meetings. */
    data object OtherDraft : PageLine {
        override val key get() = "other-draft"
    }
}

/** A count is said only when it is all of them: the computer never lists more than [MAX_DATA_PAGE]. One is not counted. */
private fun title(section: ProjectSection, total: Int, what: String): PageLine.Title {
    val count = total.takeIf { it in 2..<MAX_DATA_PAGE }
    return PageLine.Title(section, listOfNotNull("See all", count).joinToString(" "), listOfNotNull("See all", count, what).joinToString(" "))
}

/** The way to all of the boards and back to a few of them, where there are more than a few. */
private fun boardsTitle(boards: BoardsOnPage): PageLine.Title = when {
    boards.count <= BOARDS_SHOWN -> PageLine.Title(ProjectSection.Boards)
    boards.all -> PageLine.Title(ProjectSection.Boards, "Show fewer", "Show fewer boards")
    else -> PageLine.Title(ProjectSection.Boards, "See all ${boards.count}", "See all ${boards.count} boards")
}

/** One part of the page that is read from the computer: whether there is anything of it yet, and what went wrong last. */
internal data class PagePart(val known: Boolean, val problem: String?)

/** One reason stopped every part of the page: it is said once, above them all. */
internal fun nothingRead(parts: List<PagePart>): Boolean = parts.isNotEmpty() && parts.all { !it.known && it.problem != null }

/**
 * What to say above the page. Without anything read, the reason. With something read before, why
 * it could not be read again: the rows stay. A single section that never arrived says so itself.
 */
internal fun pageProblem(parts: List<PagePart>): String? =
    if (nothingRead(parts)) parts.first().problem else parts.firstOrNull { it.known && it.problem != null }?.problem

/**
 * Everything on a project's page. A section whose things are not known yet says so, one that
 * could not be read says that, and only one that was looked through is called empty.
 *
 * @param ownDraft the title of this project's unsaved meeting, null without one.
 * @param editing which meeting that is. A saved one that is being changed is listed once, as not saved yet.
 * @param otherDraft another project's unsaved meeting is in the notebook, which holds only one.
 * @param boards an older computer only answers questions about them.
 */
internal fun projectLines(
    chats: ChatList?, chatsFailed: Boolean, openChat: String?,
    items: ProjectItems?, itemsFailed: Boolean,
    meetings: List<MeetingSummary>?, meetingsFailed: Boolean,
    ownDraft: String? = null, editing: String? = null, otherDraft: Boolean = false, saidAbove: Boolean = false,
    boards: BoardsOnPage = BoardsOnPage(BoardPart.Questions),
): List<PageLine> = buildList<PageLine> {
    fun unknown(section: ProjectSection, failed: Boolean) {
        add(if (failed) PageLine.Failed(section, saidAbove) else PageLine.Loading(section))
    }
    fun work(section: ProjectSection, kinds: List<LibraryKind>) {
        val newest = items?.of(kinds).orEmpty().take(NEWEST)
        when {
            items == null -> unknown(section, itemsFailed)
            newest.isNotEmpty() -> newest.forEach { add(PageLine.Work(it)) }
            // The list itself could not be read again. That is said above, over the rows that are left.
            itemsFailed && kinds.any { it in items.unread } -> add(PageLine.Failed(section, saidAbove = true))
            kinds.any { it in items.unread } -> unknown(section, items.problem != null)
            else -> add(PageLine.Empty(section))
        }
    }

    add(boardsTitle(boards))
    // What somebody began and did not save stands above everything else, also on a computer that is asked in the chat.
    if (boards.unsavedTask != null) add(PageLine.OwnTask(boards.unsavedTask))
    if (boards.unsavedName != null) add(PageLine.OwnBoard(boards.unsavedName))
    when (boards.part) {
        BoardPart.Questions -> {
            add(PageLine.Answers(ProjectSection.Boards))
            BOARD_QUESTIONS.forEach { add(PageLine.Question(ProjectSection.Boards, it)) }
        }
        BoardPart.Loading -> add(PageLine.Loading(ProjectSection.Boards))
        BoardPart.Unread -> add(PageLine.Failed(ProjectSection.Boards, saidAbove))
        BoardPart.Boards -> {
            if (boards.first) add(PageLine.FirstBoard)
            boards.rows.forEach { add(PageLine.Board(it)) }
            add(PageLine.NewBoard(boards.most.takeIf { boards.count >= it }))
        }
    }

    val newestChats = chats?.chats.orEmpty().take(NEWEST)
    add(if (chats != null && newestChats.isNotEmpty()) title(ProjectSection.Chats, chats.total, "chats") else PageLine.Title(ProjectSection.Chats))
    when {
        chats == null -> unknown(ProjectSection.Chats, chatsFailed)
        newestChats.isEmpty() -> add(PageLine.Empty(ProjectSection.Chats))
        else -> newestChats.forEach { add(PageLine.Chat(it, it.id == (openChat ?: chats.open))) }
    }

    add(
        if (items?.of(FILE_KINDS).isNullOrEmpty()) PageLine.Title(ProjectSection.Files)
        else PageLine.Title(ProjectSection.Files, "See all", "See all files and notes"),
    )
    work(ProjectSection.Files, FILE_KINDS)

    val newestMeetings = otherMeetings(meetings.orEmpty(), editing).sortedByDescending { it.updated }.take(NEWEST)
    add(if (!meetings.isNullOrEmpty()) title(ProjectSection.Meetings, meetings.size, "meetings") else PageLine.Title(ProjectSection.Meetings))
    when {
        otherDraft -> add(PageLine.OtherDraft)
        meetings == null -> unknown(ProjectSection.Meetings, meetingsFailed)
        newestMeetings.isNotEmpty() -> newestMeetings.forEach { add(PageLine.Meeting(it)) }
        ownDraft == null -> add(PageLine.Empty(ProjectSection.Meetings))
    }
    if (ownDraft != null) add(PageLine.OwnDraft(ownDraft))

    // The browser behind this button holds every kind, so it is offered as soon as there is anything.
    add(if (items?.rows?.isNotEmpty() == true) PageLine.Title(ProjectSection.Artifacts, "See all", "See all artifacts") else PageLine.Title(ProjectSection.Artifacts))
    work(ProjectSection.Artifacts, ARTIFACT_KINDS)
    items?.notice?.takeIf { it.isNotBlank() }?.let { add(PageLine.Told(it)) }

    add(PageLine.Title(ProjectSection.Ask))
    add(PageLine.Answers(ProjectSection.Ask))
    PROJECT_QUESTIONS.forEach { add(PageLine.Question(ProjectSection.Ask, it)) }
    // Where the boards themselves stand on the page, the reminders are still worth asking for.
    if (boards.part != BoardPart.Questions) add(PageLine.Question(ProjectSection.Ask, REMINDERS))
}.distinctBy { it.key }

/** "Today", "Yesterday", "28 Dec", or "28 Dec 2025" in another year. Null when the computer gave no time. */
internal fun dayWords(thenMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String? {
    if (thenMs <= 0) return null
    val day = Instant.ofEpochMilli(thenMs).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val ago = ChronoUnit.DAYS.between(day, today)
    return when {
        ago <= 0 -> "Today"
        ago == 1L -> "Yesterday"
        else -> DateTimeFormatter.ofPattern(if (day.year == today.year) "d MMM" else "d MMM uuuu", locale).format(day)
    }
}

// ---------------------------------------------------------------------------------------
// What is open in one project
// ---------------------------------------------------------------------------------------

/** Stands for a meeting that is being started and has no name of its own yet. */
internal const val NEW_MEETING = ""

/**
 * How far a list is scrolled. What a list works with holds on to the screen it is drawn on, and
 * Android makes a new screen when its theme changes: [letGo] keeps the place and nothing else.
 */
internal class ListPlace {
    private var item = 0
    private var offset = 0
    private var held: LazyListState? = null
    val list: LazyListState get() = held ?: LazyListState(item, offset).also { held = it }

    fun letGo() {
        val shown = held ?: return
        item = shown.firstVisibleItemIndex
        offset = shown.firstVisibleItemScrollOffset
        held = null
    }

    /** Remembers this place for a list that is off the screen. Calling the answer leads back to it. */
    fun mark(): () -> Unit {
        letGo()
        val place = item to offset
        return {
            held = null
            item = place.first
            offset = place.second
        }
    }
}

/**
 * One project's page: what was read for it, what is open over it, and the searches and places in
 * its lists. It outlives folding, resizing and a reconnect. Another project gets a page of its
 * own, so nothing typed or chosen here can show up there.
 */
@Stable
internal class ProjectPageState(val project: String) {
    /** The full list that is open: Chats, Library, Meetings or Boards; Page for none. */
    var list by mutableStateOf(ProjectDetail.Page)
        private set
    var work by mutableStateOf<SelectedWork?>(null)
        private set
    var readerOffsets by mutableStateOf(listOf(0L))
    var meeting by mutableStateOf<String?>(null)
        private set
    /** The meeting is still being fetched from the computer. */
    var openingMeeting by mutableStateOf(false)
        private set
    /** Why the meeting did not open. Only the person asks again. */
    var meetingProblem by mutableStateOf<String?>(null)
        private set
    /** The meeting was chosen in the full list, so leaving it goes back there. */
    var meetingFromList by mutableStateOf(false)
        private set
    /** A task is open: over its board, where [list] is that, or else over the page. */
    private var task by mutableStateOf(false)
    /** The name of a board is being written, over a board or over the page in the same way. */
    private var boardName by mutableStateOf(false)
    /** The task the person asked for, and whether on the board, while another one has words that are not saved. */
    var askedTask by mutableStateOf<Pair<OpeningTask, Boolean>?>(null)
    /** The board the person wants to name, null for a new one, while the name of another one is not saved. */
    var askedName by mutableStateOf<AskedName?>(null)
    var showArchived by mutableStateOf(false)
    /** Every board stands on the page, and not only a few of many. */
    var allBoards by mutableStateOf(false)
    /** A chat is being opened on the computer: a second tap must not open another. */
    var openingChat by mutableStateOf(false)

    var chatSearch by mutableStateOf("")
    var librarySearch by mutableStateOf("")
    var filter by mutableStateOf<LibraryKind?>(null)

    /** Said on every part of the project until the person hides it. */
    var notice by mutableStateOf<Notice?>(null)
    /** Counts the times the person or a change asked for everything to be read again. */
    var refresh by mutableIntStateOf(0)
    /** The section the page still has to be brought to. */
    var jump by mutableStateOf<ProjectSection?>(null)

    var chats by mutableStateOf<ChatList?>(null)
        private set
    var chatsProblem by mutableStateOf<String?>(null)
        private set
    var items by mutableStateOf<ProjectItems?>(null)
        private set
    var itemsProblem by mutableStateOf<String?>(null)
        private set
    /** Counted, because a read that is given up ends after the one that took its place began. */
    private var reads by mutableIntStateOf(0)
    val reading: Boolean get() = reads > 0
    /** Every project, for the names in the reader and for linking saved work. */
    var projects by mutableStateOf<List<LibraryProject>>(emptyList())

    private val scrolled = ListPlace()
    private val chatsScrolled = ListPlace()
    private val meetingsScrolled = ListPlace()
    private val boardScrolled = ListPlace()
    private val places = listOf(scrolled, chatsScrolled, meetingsScrolled, boardScrolled)
    val scroll get() = scrolled.list
    val chatScroll get() = chatsScrolled.list
    val meetingScroll get() = meetingsScrolled.list
    val boardScroll get() = boardScrolled.list

    /** The screen is gone. Only how far its lists were scrolled is left of it. */
    fun letGo() = places.forEach { it.letGo() }

    /** What was said above the page last. */
    private var said = emptyList<String>()

    /** Whether [words] say something that was not said yet. Asked once for each time they change. */
    fun news(words: List<String>): Boolean {
        val new = words.any { it !in said }
        said = words
        return new
    }

    /** What was open and typed when a chat opened from here took its place. */
    private var left: (() -> Unit)? = null

    /** A chat opens from here. [comeBack] shows the page as it is now. */
    fun goToChat() {
        val open = list
        val thing = work
        val offsets = readerOffsets
        val notes = meeting
        val overList = meetingFromList
        val writing = task to boardName
        val words = chatSearch to librarySearch
        val kind = filter
        val places = places.map { it.mark() }
        left = {
            jump = null
            places.forEach { it() }
            openList(open)
            work = thing
            readerOffsets = offsets
            meeting = notes
            meetingFromList = overList
            task = writing.first
            boardName = writing.second
            chatSearch = words.first
            librarySearch = words.second
            filter = kind
        }
    }

    /** @param draft the meeting that is in the notebook now: one that was closed meanwhile is not opened again. */
    fun comeBack(draft: String?) {
        left?.invoke()
        left = null
        if (meeting != draft) closeMeeting()
    }

    /**
     * @param draft the meeting that is in the notebook now, whichever project it belongs to.
     * @param tasks what is being written about this project's boards. What is saved is not open any more,
     *   and a board that was just made takes the place of its name.
     */
    fun showing(draft: String?, tasks: TaskBookState = TaskBookState()): ProjectDetail = when {
        boardName && tasks.naming != null -> ProjectDetail.BoardName
        makesBoard(tasks) -> ProjectDetail.Boards
        task && tasks.task != null -> ProjectDetail.Task
        meeting != null && (openingMeeting || meetingProblem != null || draft == meeting) -> ProjectDetail.Meeting
        work != null -> ProjectDetail.Work
        else -> list
    }

    /** The name that was being written here has become a board, which is to be opened. */
    fun makesBoard(tasks: TaskBookState): Boolean = boardName && tasks.naming == null && tasks.made != null

    /** Back to the page itself, at one of its sections. */
    fun home(section: ProjectSection) {
        openList(ProjectDetail.Page)
        jump = section
    }

    /** Left altogether. What was read stays for the next visit; what was typed or chosen does not. */
    fun leave() {
        openList(ProjectDetail.Page)
        chatSearch = ""
        librarySearch = ""
        filter = null
        notice = null
        jump = null
        askedTask = null
        askedName = null
        showArchived = false
        allBoards = false
    }

    fun openList(list: ProjectDetail) {
        this.list = list
        closeAll()
    }

    /** What is open over the list or the page. The list stays. */
    private fun closeAll() {
        closeWork()
        closeMeeting()
        closeWriting()
    }

    /** The words are in the project's TaskBook: closing drops none of them. */
    private fun closeWriting() {
        task = false
        boardName = false
    }

    /** The board that was open stays under what is written, so Back returns to it. */
    val overBoard: Boolean get() = list == ProjectDetail.Boards

    /** @param overBoard it was chosen on the board, so Back returns to that. */
    fun openTask(overBoard: Boolean) {
        if (!overBoard) list = ProjectDetail.Page
        closeAll()
        task = true
    }

    /** @param overBoard it was asked for on a board, so Back returns to that, and else to the page. */
    fun openBoardName(overBoard: Boolean) {
        if (!overBoard) list = ProjectDetail.Page
        closeAll()
        boardName = true
    }

    fun openLibrary(kind: LibraryKind?) {
        filter = kind
        openList(ProjectDetail.Library)
    }

    /** @param overList it was chosen in the list that is open, so Back returns to that list. */
    fun openWork(work: SelectedWork, overList: Boolean) {
        // Already open: the part that is being read stays.
        if (this.work?.item?.key == work.item.key && meeting == null) return
        if (!overList) list = ProjectDetail.Page
        closeMeeting()
        closeWriting()
        this.work = work
        readerOffsets = listOf(0L)
    }

    fun openMeeting(id: String, overList: Boolean, opening: Boolean) {
        if (!overList) list = ProjectDetail.Page
        closeWork()
        closeWriting()
        meeting = id
        meetingFromList = overList
        openingMeeting = opening
        meetingProblem = null
    }

    private fun closeWork() {
        work = null
        readerOffsets = listOf(0L)
    }

    fun closeMeeting() {
        meeting = null
        openingMeeting = false
        meetingProblem = null
    }

    /** One step back: from a thing to the list it was in, from a list to the page. */
    fun close(showing: ProjectDetail) {
        when (showing) {
            ProjectDetail.Meeting -> closeMeeting()
            ProjectDetail.Work -> closeWork()
            ProjectDetail.Task, ProjectDetail.BoardName -> closeWriting()
            else -> list = ProjectDetail.Page
        }
    }

    /** The meeting [id] was fetched, or could not be. Then the reason stands in its place. */
    fun meetingArrived(id: String, book: NotebookState) {
        if (meeting != id || !openingMeeting) return
        openingMeeting = false
        val draft = book.draft
        when {
            draft != null && draft.project == project && (id == NEW_MEETING || draft.id == id) -> meeting = draft.id
            // With unsaved words in the notebook the reason is about those, and is said with them.
            book.error != null && !book.unsaved -> meetingProblem = book.error
            else -> {
                closeMeeting()
                // Only this project's own list can tell. The notebook may have gone to another project meanwhile.
                if (id != NEW_MEETING && !book.unsaved && book.list?.project == project) {
                    notice = Notice(Tone.Warning, "That meeting is no longer in this project.")
                }
            }
        }
    }

    /** [item] was linked or unlinked: what was read before is out of date. Something else opened meanwhile stays open. */
    fun changed(item: LibraryItem, message: String) {
        if (work?.item?.key == item.key) closeWork()
        notice = Notice(Tone.Success, message)
        refresh++
    }

    /** The notebook is in use here: a meeting is open, or on its way. */
    fun usesNotebook(draft: String?): Boolean = meeting != null && (openingMeeting || meeting == draft)

    /** Beside a chat another project's draft can be opened over this page. In Projects it shows under its own project only. */
    fun closeOthersMeeting(book: NotebookState) {
        val draft = book.draft ?: return
        if (draft.project != project && draft.id == meeting) closeMeeting()
    }

    /** What was read before stays on screen until the answer is here, and when there is none. */
    suspend fun readChats(ask: suspend (String) -> Outcome<ChatList>) {
        reads++
        try {
            val reply = ask(project)
            // The store answers a read that was given up as if the computer were away.
            currentCoroutineContext().ensureActive()
            when (reply) {
                is Outcome.Ok -> {
                    chats = reply.value
                    chatsProblem = null
                }
                is Outcome.Failed -> chatsProblem = reply.message
            }
        } finally {
            reads--
        }
    }

    /** Every section of the page was looked through once. */
    val itemsComplete: Boolean get() = items?.unread?.isEmpty() == true

    suspend fun readItems(ask: suspend (LibraryQuery) -> Outcome<LibraryPage>) {
        val keep = itemsComplete
        reads++
        try {
            var late: String? = null
            val failed = readProjectItems(project, show = { known ->
                projects = known.projects
                // A second look replaces complete rows once, when it is complete too. Until then they stay.
                if (!keep || known.unread.isEmpty()) items = known else late = known.problem
            }) { query -> ask(query).also { currentCoroutineContext().ensureActive() } }
            itemsProblem = failed ?: late
        } finally {
            reads--
        }
    }
}

/** @property board null for a new one. @property overBoard it was asked for on a board. */
internal data class AskedName(val board: BoardSummary?, val overBoard: Boolean)

// ---------------------------------------------------------------------------------------
// The meeting draft
// ---------------------------------------------------------------------------------------

/** What this project's unsaved meeting is called, null without one. */
internal fun NotebookState.ownDraft(project: String): String? =
    draft?.takeIf { unsaved && it.project == project }?.let { it.title.trim().ifEmpty { "New meeting" } }

internal val NotebookState.shownProject: String get() = list?.name ?: projectName ?: "another project"

/** The draft of another project that keeps [project]'s meetings from being opened. */
internal fun NotebookState.otherDraft(project: String): Boolean = unsaved && draft?.project != project

internal fun otherDraftWords(other: String) = "You have an unsaved meeting in $other."

/** Whether [project]'s meetings still have to be asked for. A failure waits for the person or for the connection. */
internal fun meetingsNeeded(book: NotebookState, project: String): Boolean = when {
    book.busy -> false
    book.draft != null -> book.draft.project != project && !book.unsaved
    book.list != null -> book.list.project != project
    else -> book.error == null
}

/** What to say about this project's meeting while something else of the project is on screen. */
internal data class MeetingWords(val tone: Tone, val text: String, val opens: Boolean)

/** Words that are only not saved yet are a row of the page. A failure or an answer is said wherever the person is. */
internal fun hiddenMeeting(book: NotebookState, project: String, onScreen: Boolean): MeetingWords? {
    val draft = book.draft ?: return null
    if (onScreen || draft.project != project || book.busy) return null
    val name = draft.title.trim().ifEmpty { "New meeting" }
    return when {
        book.newer != null -> MeetingWords(Tone.Warning, "“$name” changed on your computer.", opens = true)
        book.error != null -> MeetingWords(Tone.Danger, "“$name”: ${book.error}", opens = true)
        book.confirmation != null -> MeetingWords(if (book.unsaved) Tone.Info else Tone.Success, "“$name”: ${book.confirmation}", opens = book.unsaved)
        else -> null
    }
}

/** Shows [project]'s meetings. Another project's meeting with nothing unsaved is put away for it; unsaved words stay. */
internal fun MeetingNotebook.showMeetings(project: LibraryProject) {
    val now = state.value
    if (now.draft != null && now.draft.project != project.id && !now.busy && !now.unsaved) reset()
    openProject(project.id, project.name)
}

/**
 * Reads [project]'s meetings again. Unsaved words, and a meeting that is on screen ([shown]),
 * are left alone, and only miss their list when they come from the phone's own storage. One that
 * only stayed behind is closed.
 */
internal fun MeetingNotebook.reloadMeetings(project: LibraryProject, shown: Boolean) {
    val now = state.value
    when {
        now.draft != null && (shown || now.busy || now.unsaved) -> if (now.draft.project == project.id) readList()
        now.draft != null && now.draft.project == project.id -> back()
        now.draft == null && now.list?.project == project.id -> if (!now.busy) refresh()
        else -> showMeetings(project)
    }
}

/**
 * Opens a meeting of [project], or a new one for [NEW_MEETING]. It only reads: nothing is saved
 * or sent again, and a draft that is not saved is left as it is.
 *
 * @param wanted false once the person has chosen something else meanwhile.
 */
internal suspend fun MeetingNotebook.openMeeting(project: LibraryProject, id: String, wanted: () -> Boolean) {
    state.first { !it.busy }
    if (!wanted()) return
    val before = state.value
    if (before.draft != null) {
        if (before.unsaved || before.draft.project == project.id && before.draft.id == id) return
        if (before.draft.project == project.id) back() else reset()
    }
    openProject(project.id, project.name)
    state.first { !it.busy }
    // Another page may have turned the notebook to its own project while this one waited.
    if (!wanted() || state.value.list.let { it != null && it.project != project.id }) return
    if (id == NEW_MEETING) create() else read(id)
    state.first { !it.busy }
}

/**
 * The page beside a chat is gone. A meeting that is open on it waits for the return, and what is
 * open in More stays open there.
 */
internal fun MeetingNotebook.leaveChatPage(page: ProjectPageState) {
    val now = state.value
    if (!now.open && !page.usesNotebook(now.draft?.id)) putAway()
}

// ---------------------------------------------------------------------------------------
// Room
// ---------------------------------------------------------------------------------------

/** From this width a project's page and what is open in it stand side by side. */
internal val PROJECT_SPLIT_WIDTH = 560.dp

/** The gap between the two. Nothing is drawn in it, so an unfolded phone can fold there. */
internal val PROJECT_GUTTER = 18.dp

/**
 * How wide the page is beside what is open. The tabs stand to the left of both, so the gap falls
 * on the middle of the window, where an unfolded phone has its fold. On a tablet the page stops
 * growing and the rest goes to what is being read.
 */
internal fun projectListWidth(available: Dp): Dp =
    ((available - Layout.navigationRail - PROJECT_GUTTER) / 2).coerceIn(220.dp, 360.dp)

/**
 * What just happened, or went wrong, stands still above a project's list only where the list keeps
 * most of the height beside it. With less it is the first thing in the list, so that all of it,
 * and the button that deals with it, can be reached.
 */
internal fun newsStays(height: Dp, fontScale: Float): Boolean = height >= 480.dp * fontScale

/** What keeps its place around a project's scrolling list. The rest scrolls along with the rows. */
internal data class FixedParts(val top: Boolean, val bottom: Boolean)

/**
 * With too little height (a phone on its side, very large text) the header, and then the button
 * under the list too, would leave no room for the rows between them.
 */
internal fun fixedParts(height: Dp, fontScale: Float): FixedParts =
    FixedParts(top = height >= 320.dp * fontScale, bottom = height >= 160.dp * fontScale)
