/*
 * Where the parts of a project are to be found, decided from what the computer shows and what it
 * tells of its projects. Pure: `CodeNavigate.kt` goes there.
 *
 * On a current computer Git, the list of sessions and the terminal can be a page of their own.
 * Then nothing of the open session is on the screen there, not even its name, and no button leads
 * back to it. The computer still says which session it is, and opens it when asked.
 */
package ai.sovra.remote.protocol

/** The computer shows a page of its own where the open session was: Git, the list of sessions or a terminal. */
val CodeScreen.elsewhere: Boolean
    get() = conversation == null && start == null &&
        (gitMap != null || overview != null || (terminal != null && projects == null && files == null && viewer == null && review == null))

/**
 * The same, but of the project that was open: its Git or a terminal. The list of sessions can be
 * the one of another project, and then nothing of the open session belongs to it.
 */
val CodeScreen.ownPage: Boolean get() = elsewhere && overview == null

/** How the conversation comes back to the front on the computer. */
sealed interface CodeWay {
    data object Here : CodeWay
    data class Press(val button: UiElement) : CodeWay
    /** Ask the computer for this session, as Sessions does. */
    data class Open(val session: String) : CodeWay
    /** Nothing leads back: a project has to be chosen. */
    data object None : CodeWay
}

/** @param session the session the computer says is open, unless it was asked for already or cannot be. */
fun wayToConversation(screen: CodeScreen, session: String?): CodeWay {
    if (screen.conversation != null || screen.start != null) return CodeWay.Here
    if (screen.elsewhere && !session.isNullOrBlank()) return CodeWay.Open(session)
    // From New session the button shows every agent first, and from there it goes back on an older
    // computer. A narrow window has no such button: there the way is to choose a project.
    val button = if (screen.elsewhere) screen.bar.agents
    else screen.projects?.close ?: screen.projects?.let { screen.bar.projects } ?: screen.viewer?.back ?: screen.files?.close ?: screen.files?.let { screen.bar.files }
    return button?.let(CodeWay::Press) ?: CodeWay.None
}

/** What the computer shows in the conversation's place, and what the way back does there when it does not lead to the conversation itself. */
fun codeElsewhere(screen: CodeScreen, way: CodeWay): String {
    val what = when {
        screen.overview != null -> "your sessions"
        screen.gitMap != null -> "Git history"
        screen.projects != null -> "your projects"
        screen.viewer != null -> "a file"
        screen.files != null -> "this project’s files"
        screen.review != null -> REVIEW_CHANGES
        else -> "another part of Code"
    }
    val first = if (screen.ownPage && way is CodeWay.Press) " It doesn’t say which session is open, so your sessions come up there first." else ""
    return "Your computer is showing $what.$first"
}

/** The computer can be asked for [session], and every part of its project is reached from there. */
fun comesBack(screen: CodeScreen, session: String?) = screen.elsewhere && !session.isNullOrBlank()

/** A project is open, and so there is something to open in it: also while its Git has the page there. */
fun hasProject(screen: CodeScreen) =
    screen.bar.project != null || screen.bar.more != null || screen.bar.files != null || screen.ownPage

/** In a narrow window there the projects can stand before them. */
fun offersFiles(screen: CodeScreen, session: String?) =
    screen.files != null || screen.bar.files != null || (screen.projects != null && screen.bar.project != null) || comesBack(screen, session)

fun offersMore(screen: CodeScreen, session: String?) = screen.more != null || screen.bar.more != null || comesBack(screen, session)

fun offersReview(screen: CodeScreen, session: String?) = screen.review != null || screen.bar.review != null || comesBack(screen, session)

/** The project Code is about, and its folder once the computer's records say which one it is. */
data class CodeOpenProject(val name: String, val folder: String? = null)

/** The computer's bar names it, and where it does not, its page or the open session does. */
fun codeOpenProject(screen: CodeScreen, board: AgentBoard?, session: String?): CodeOpenProject? {
    if (screen.bar.project == null && screen.conversation == null && !screen.ownPage) return null
    val agent = board?.agents?.firstOrNull { it.id == session }
    val listed = agent?.let(board::folderOf)?.let { folder -> board.projects.firstOrNull { it.folder == folder } }
    val name = listOf(screen.bar.project, screen.gitMap?.project, listed?.name, agent?.project).firstOrNull { !it.isNullOrBlank() } ?: return null
    // Without the session on the list, only a name that one project has says which folder it is.
    return CodeOpenProject(name, (listed ?: board?.projects?.singleOrNull { it.name == name })?.folder)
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

/**
 * Every folder once. The computer's own list has all projects, so what its records know is added
 * only where that list is an older one, which holds sessions to go on with.
 */
fun codeProjectLines(projects: CodeProjects, board: AgentBoard?, words: String): List<CodeProjectLine> {
    val known = board?.projects.orEmpty()
    fun listed(name: String) = known.singleOrNull { it.name == name || "${it.name} in ${it.folder}" == name }
    if (projects.projectEntries.isNotEmpty()) return projects.projectEntries
        .filter { words.isBlank() || it.name.contains(words, true) || it.summary?.contains(words, true) == true }
        .map { CodeProjectLine(entry = it, listed = listed(it.name)) }
    val sessions = projects.rows.map { CodeProjectLine(session = it, listed = if (it.archived) null else listed(it.title)) }
    if (projects.archived?.chosen == true) return sessions
    val there = sessions.mapNotNull { it.listed }
    val rest = known.filter { it !in there && (words.isBlank() || it.name.contains(words, true) || it.folder.contains(words, true)) }
    return rest.map { CodeProjectLine(listed = it) } + sessions
}
