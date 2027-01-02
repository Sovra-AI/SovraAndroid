/*
 * Where the parts of a project are to be found, decided from what the computer shows and what it
 * tells of its projects. Pure: `CodeNavigate.kt` goes there.
 *
 * On a current computer Git, the list of sessions and the terminal can be a page of their own.
 * Then nothing of the open session is on the screen there, not even its name, and no button says
 * that it leads back. The computer still says which session it is.
 */
package ai.sovra.remote.protocol

/** The computer shows a page of its own where the open session was: Git, the list of sessions or a terminal. */
val CodeScreen.elsewhere: Boolean
    get() = conversation == null && start == null &&
        (gitMap != null || overview != null || (terminal != null && projects == null && files == null && viewer == null && review == null && liveOutput == null && pins == null))

/**
 * The same, but of the project that was open: its Git or a terminal. The list of sessions can be
 * the one of another project, and then nothing of the open session belongs to it.
 */
val CodeScreen.ownPage: Boolean get() = elsewhere && overview == null

/** In a small window there the list of projects has the whole page, and what is under it does not show. */
val CodeScreen.listCovers: Boolean
    get() = projects != null && conversation == null && start == null && !elsewhere && files == null && viewer == null && liveOutput == null && pins == null

/** Something else has the conversation's place: a page of its own, the list, or a part of its project. */
val CodeScreen.covered: Boolean get() = conversation == null && start == null

/** @property what has the conversation's place on the page of its session, and [close] the button there that gives it back. */
private class CodeCover(val what: String, val close: UiElement?)

/** What stands beside the list of projects in a wide window comes first: that list is not in the way there. */
private val CodeScreen.cover: CodeCover?
    get() = when {
        liveOutput?.back != null -> CodeCover("your project running", liveOutput.back)
        pins != null -> CodeCover("the pins of your board", pins.back ?: pins.close)
        viewer != null -> CodeCover("a file", viewer.back ?: projects?.let { it.close ?: bar.projects })
        projects != null -> CodeCover("your projects", projects.close ?: bar.projects)
        files != null -> CodeCover("this project’s files", files.close ?: bar.files)
        else -> null
    }

/** The next step of the way that brings the conversation back to the front on the computer. */
sealed interface CodeWay {
    /** It is there, or the page that the person needs instead of it. */
    data object Here : CodeWay
    /** @property uncovers it only closes what covers the page, and turns none. */
    data class Press(val button: UiElement, val uncovers: Boolean = false) : CodeWay
    /** The computer does not name the session yet that was opened. Nothing is pressed until then. */
    data object Wait : CodeWay
    /** Nothing leads there. */
    data object None : CodeWay
}

/**
 * The way back to the conversation, one step at a time, each from what the computer shows by then.
 *
 * Whatever covers the conversation is closed: the list, the files, a file, the pins of a board and
 * the running page, which can lie over each other. From Git, the sessions and New session no button
 * leads back: there `Start something new` in the list of projects shows the Start page, and the
 * same button on that page goes back to the open session. In a small window the list closes with
 * every press and has to be opened again. An older computer goes back with its Sessions button.
 *
 * @param ask what the person did.
 * @param startedFor the session for which an earlier way opened the Start page and did not come to its end.
 * @param remember told the session before the Start page opens for it, as nothing may come back after
 * that press, and null when it was not pressed after all.
 */
class CodeWayBack(private val ask: CodeAsk = CodeAsk.Came, private val startedFor: String? = null, private val remember: (String?) -> Unit = {}) {
    /** It began at a page without a way back of its own, or came to one. */
    var elsewhere = false
        private set
    /** It ends on the sessions: the open one is not of the project that the computer shows. */
    var astray = false
        private set
    /** It ends on the Start page although a session was opened: a new project waits there for its place. */
    var placeFirst = false
        private set
    /** The project in front there, when the list last said it. */
    var front: String? = null
        private set
    /** A session was opened for it, and the conversation that shows may still be the one before. */
    val opens get() = ask is CodeAsk.Opened
    /** Words that waited on the Start page went on into the session's message box. */
    val carried get() = done.carried

    /** What was seen last where no list was in the way. */
    private enum class Under { Start, Elsewhere }
    private var under: Under? = null
    private var waiting: CodeWaits? = null

    /** What this way has pressed so far. */
    private data class Done(
        val started: Boolean = false, val leftStart: Boolean = false, val carried: Boolean = false, val listed: Boolean = false,
        /** The session for which the Start page was opened, as [remember] was told. */
        val startedFor: String?,
    )
    private var done = Done(startedFor = startedFor)
        set(value) {
            if (value.startedFor != field.startedFor) remember(value.startedFor)
            field = value
        }
    private var before = done

    /** The list of projects stood beside the page before. */
    private var stood: Boolean? = null
    private var arrived = false
    /** The list of projects there has no such button. */
    private var older = false
    private var sessions = 0

    /** @param session the session that the computer says is open. */
    fun next(screen: CodeScreen, session: String?): CodeWay {
        val list = screen.projects
        val new = list?.startNew
        list?.projectEntries?.singleOrNull { it.showing }?.let { front = it.name }
        if (stood == null) stood = list != null && !screen.listCovers
        if (screen.start != null) {
            under = Under.Start
            waiting = screen.start.waits
        } else if (screen.elsewhere) under = Under.Elsewhere
        // It was there. Whoever turned the page since then wants that one.
        if (arrived) return CodeWay.Here
        // An older computer does not say which session it is.
        if (ask is CodeAsk.Opened && session != ask.session && !(session.isNullOrBlank() && screen.conversation != null)) return CodeWay.Wait
        return when {
            screen.conversation != null -> {
                arrived = true
                done = done.copy(startedFor = null)
                // The list that this way opened beside the page does not stay there.
                val tidy = list != null && done.listed && stood == false
                (list?.close ?: screen.bar.projects)?.takeIf { tidy }?.let(CodeWay::Press) ?: CodeWay.Here
            }
            screen.start != null -> if (!leavesStart(session)) {
                placeFirst = ask is CodeAsk.Opened && waiting != null
                CodeWay.Here
            } else {
                elsewhere = true
                press(new ?: screen.bar.projects.takeIf { list == null })
            }
            screen.elsewhere -> {
                elsewhere = true
                older = older || (list != null && new == null)
                when {
                    done.leftStart && screen.overview != null -> {
                        astray = true
                        CodeWay.Here
                    }
                    // From New session the button shows every session first, and from there an older computer goes back.
                    older || (list == null && screen.bar.projects == null) -> press(screen.bar.agents.takeIf { ++sessions <= 2 })
                    else -> press(new ?: screen.bar.projects)
                }
            }
            // The list covers a page that was seen. Of any other it is not known what the button does there.
            new != null && screen.listCovers && (under == Under.Elsewhere || (under == Under.Start && leavesStart(session))) -> CodeWay.Press(new)
            else -> {
                older = older || (elsewhere && screen.listCovers)
                screen.cover?.close?.let { CodeWay.Press(it, uncovers = true) } ?: CodeWay.None
            }
        }
    }

    /**
     * What waits on the Start page needs that page. Only when the person opened a session does the
     * way go on with their words, which are in its message box then. A new project, one without words
     * or one for a board, stays: that session would get its board.
     */
    private fun leavesStart(session: String?): Boolean = !session.isNullOrBlank() && when (waiting) {
        null -> ask is CodeAsk.Opened || done.started || startedFor == session
        CodeWaits.Request -> ask is CodeAsk.Opened
        CodeWaits.Project -> false
    }

    /** [button], which [next] named for [screen], is pressed now. */
    fun pressing(button: UiElement, screen: CodeScreen, session: String?) {
        before = done
        val new = button.target == screen.projects?.startNew?.target
        val leaves = new && (screen.start != null || (screen.listCovers && under == Under.Start))
        done = done.copy(
            started = done.started || (new && !leaves),
            leftStart = leaves,
            carried = done.carried || (leaves && waiting == CodeWaits.Request),
            listed = done.listed || (screen.projects == null && button.target == screen.bar.projects?.target),
            startedFor = if (new && !leaves) session?.ifBlank { null } else done.startedFor,
        )
        // It turns the page, and a list there covers another one from now on.
        if (new) under = null
    }

    /** Somebody turned the page meanwhile, and nothing was pressed. A list there can cover another page now. */
    fun notPressed() {
        done = before
        under = null
    }

    private fun press(button: UiElement?): CodeWay = button?.let(CodeWay::Press) ?: CodeWay.None
}

/**
 * What has the page of Code on the computer. A press that turns it is meant for this page only: on
 * the next one the same button leads somewhere else.
 */
data class CodePage(val session: String?, val overview: String?, val request: String?, val waits: CodeWaits?, private val parts: List<Boolean>) : CodeReview {
    override fun matches(snapshot: InspectResult, button: UiElement, label: String?) = codePage(snapshot) == this
    override fun changed(snapshot: InspectResult) = PAGE_TURNED
}

fun codePage(snapshot: InspectResult): CodePage? = codeScreen(snapshot)?.run {
    CodePage(
        snapshot.codeSession, overview?.label, start?.request, start?.waits,
        listOf(conversation, start, projects, files, viewer, review, more, terminal, gitMap, liveOutput, liveOutput?.back, pins).map { it != null },
    )
}

/**
 * A page with something private on it, such as a terminal of its own, has the computer's window.
 * Then every look at the window and every press in it is refused with these words.
 */
fun keepsPrivate(refusal: String?) = refusal?.startsWith("Leave the private session") == true

/** What the computer shows in the conversation's place. */
fun codeElsewhere(screen: CodeScreen, left: CodeLeft? = null): String {
    if (left != null && screen.overview != null) return "Your computer is showing the sessions of ${left.project ?: "another project"}."
    if (left?.project != null && screen.gitMap != null) return "Your computer is showing the Git history of ${left.project}."
    val what = when {
        screen.overview != null -> if (screen.overview.label?.startsWith("New ") == true) "the page for a new session" else "your sessions"
        screen.gitMap != null -> "Git history"
        else -> screen.cover?.what ?: if (screen.review != null) REVIEW_CHANGES else "another part of Code"
    }
    return "Your computer is showing $what."
}

const val GOING_BACK = "Going back to the conversation on your computer…"

/** What stands in the conversation's place here, and the one button under it. Without a button it is on its way. */
data class CodeInstead(val words: String, val button: CodeInsteadButton?)

enum class CodeInsteadButton(val label: String) {
    Sessions("See its sessions"),
    Again("Try again"),
    Start("Start something new"),
    Back("Show the conversation"),
    /** What waits on the Start page there comes back with it. */
    Request("Show your request"),
    Place("Show your new project"),
    Choose("Choose a project"),
}

/**
 * Null while the conversation shows, or the Start page that the person needs.
 *
 * @param walking what the phone goes back to the conversation for just now.
 * @param failed it was tried, and the conversation did not come.
 * @param session the open one there, unless it is held back.
 */
fun codeInstead(screen: CodeScreen, visit: CodeVisit, walking: CodeAsk?, failed: Boolean, session: String?): CodeInstead? {
    val waits = screen.start?.waits != null
    return when {
        walking is CodeAsk.Opened && session != walking.session -> CodeInstead("Opening the session on your computer…", null)
        screen.conversation != null || (waits && walking !is CodeAsk.Opened) -> null
        walking != null -> CodeInstead(GOING_BACK, null)
        visit.leftBehind(screen, session) -> CodeInstead(NOT_BACK, CodeInsteadButton.Again)
        screen.start != null -> null
        visit.left != null -> CodeInstead(codeElsewhere(screen, visit.left), CodeInsteadButton.Sessions)
        failed -> CodeInstead(NOT_BACK, CodeInsteadButton.Again)
        else -> CodeInstead(
            codeElsewhere(screen),
            when {
                CodeWayBack().next(screen, session) == CodeWay.None -> CodeInsteadButton.Choose
                visit.waits == CodeWaits.Request -> CodeInsteadButton.Request
                visit.waits == CodeWaits.Project -> CodeInsteadButton.Place
                screen.elsewhere && session.isNullOrBlank() -> CodeInsteadButton.Start
                else -> CodeInsteadButton.Back
            },
        )
    }
}

/** The open session can come back to the front, and every part of its project is reached from there. */
fun comesBack(screen: CodeScreen, session: String?, visit: CodeVisit = CodeVisit()) =
    !session.isNullOrBlank() && (screen.elsewhere || visit.leftBehind(screen, session))

/** A project is open, and so there is something to open in it: also while its Git has the page there. */
fun hasProject(screen: CodeScreen) =
    screen.bar.project != null || screen.bar.more != null || screen.bar.files != null || screen.ownPage

/**
 * In a narrow window there the projects can stand before them.
 *
 * @param comes the conversation can come back there, and with it the way to them: [comesBack].
 */
fun offersFiles(screen: CodeScreen, comes: Boolean) =
    screen.files != null || screen.bar.files != null || (screen.projects != null && screen.bar.project != null) || comes

fun offersMore(screen: CodeScreen, comes: Boolean) = screen.more != null || screen.bar.more != null || comes

/** The bar of a very narrow window there has no button for it: then it is in More. */
fun offersReview(screen: CodeScreen, comes: Boolean) = screen.review != null || screen.bar.review != null || offersMore(screen, comes)

/** Where the project runs, when it is for a board. */
fun offersConnect(screen: CodeScreen, comes: Boolean) = screen.whereRuns != null || screen.bar.runsOn != null || comes

/** The project Code is about, and its folder once the computer's records say which one it is. */
data class CodeOpenProject(val name: String, val folder: String? = null)

/**
 * The project of the open session, with the name and the folder that the computer's records have
 * for it. Where they do not hold the session, the name that shows says which project it is. The
 * name of one is never put to the folder of another, as the Git page there can be another project's.
 */
fun codeOpenProject(screen: CodeScreen, board: AgentBoard?, session: String?): CodeOpenProject? {
    if (screen.bar.project == null && screen.conversation == null && !screen.ownPage) return null
    val agent = board?.agents?.firstOrNull { it.id == session }
    val folder = agent?.let(board::folderOf)
    board?.projects?.firstOrNull { folder != null && it.folder == folder }?.let { return CodeOpenProject(it.name, it.folder) }
    val name = listOf(screen.bar.project, agent?.project, screen.gitMap?.project).firstOrNull { !it.isNullOrBlank() } ?: return null
    return CodeOpenProject(name, folder ?: board?.projects?.singleOrNull { it.name == name }?.folder)
}

/** Which page about Git the phone shows. */
sealed interface CodeGitPage {
    /** The app's own, for this project's folder. Nothing is pressed on the computer for it. */
    data class Own(val folder: String) : CodeGitPage
    /** The same page, once the person said which project: the computer does not say which one is open. */
    data class Choose(val projects: List<AgentProject>) : CodeGitPage
    /** What an older computer's own page shows. */
    data object Mirror : CodeGitPage
    /** The computer has not told of its projects yet. */
    data object NotKnown : CodeGitPage
}

/** @param tooOld the computer cannot tell of its projects at all. */
fun codeGitPage(board: AgentBoard?, tooOld: Boolean, project: CodeOpenProject?): CodeGitPage {
    if (tooOld) return CodeGitPage.Mirror
    if (board == null) return CodeGitPage.NotKnown
    if (!board.gitAvailable) return CodeGitPage.Mirror
    val folder = project?.folder
    return when {
        folder != null && board.projects.any { it.folder == folder } -> CodeGitPage.Own(folder)
        // It is still reading its projects, so the open one may come.
        board.loading -> CodeGitPage.NotKnown
        else -> CodeGitPage.Choose(board.projects)
    }
}

/**
 * One line of the page Projects.
 *
 * @property entry the project in the computer's list, which says what is saved and what waits there.
 * @property session a saved session, as an older computer lists them.
 * @property listed the project in the computer's records, which know its folder: its sessions open here then.
 */
data class CodeProjectLine(val entry: CodeProjectEntry? = null, val session: CodeProject? = null, val listed: AgentProject? = null) {
    /** What is pressed to choose it on the computer. */
    val element get() = entry?.element ?: session?.element
    val name get() = entry?.name ?: session?.title ?: listed?.name.orEmpty()
    val key get() = element?.target ?: listed?.folder.orEmpty()
}

/** The project in the folder that was chosen, or typed. The computer may be a Windows one. */
fun projectAt(path: String) = path.trim().trimEnd('/', '\\').let { folder -> CodeOpenProject(folder.substringAfterLast('/').substringAfterLast('\\').ifEmpty { folder }, folder) }

/** The project that the computer's list calls [name]. Two of one name have their folder in it. */
fun AgentBoard.projectNamed(name: String): AgentProject? = projects.singleOrNull { it.name == name || "${it.name} in ${it.folder}" == name }

/**
 * Every folder once. The computer's own list has all projects, so what its records know is added
 * only where that list is an older one, which holds sessions to go on with.
 */
fun codeProjectLines(projects: CodeProjects, board: AgentBoard?, words: String): List<CodeProjectLine> {
    val known = board?.projects.orEmpty()
    fun listed(name: String) = board?.projectNamed(name)
    if (projects.projectEntries.isNotEmpty()) return projects.projectEntries
        .filter { words.isBlank() || it.name.contains(words, true) || it.summary?.contains(words, true) == true }
        .map { CodeProjectLine(entry = it, listed = listed(it.name)) }
    val sessions = projects.rows.map { CodeProjectLine(session = it, listed = if (it.archived) null else listed(it.title)) }
    if (projects.archived?.chosen == true) return sessions
    val there = sessions.mapNotNull { it.listed }
    val rest = known.filter { it !in there && (words.isBlank() || it.name.contains(words, true) || it.folder.contains(words, true)) }
    return rest.map { CodeProjectLine(listed = it) } + sessions
}
