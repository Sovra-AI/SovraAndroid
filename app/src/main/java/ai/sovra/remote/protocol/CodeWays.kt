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
        (gitMap != null || overview != null || (terminal != null && projects == null && files == null && viewer == null && review == null))

/**
 * The same, but of the project that was open: its Git or a terminal. The list of sessions can be
 * the one of another project, and then nothing of the open session belongs to it.
 */
val CodeScreen.ownPage: Boolean get() = elsewhere && overview == null

/** The next step of the way that brings the conversation back to the front on the computer. */
sealed interface CodeWay {
    /** It is there, or the page that the person needs instead of it. */
    data object Here : CodeWay
    data class Press(val button: UiElement) : CodeWay
    /** Nothing leads there. */
    data object None : CodeWay
}

/**
 * The way back to the conversation, one step at a time, each from what the computer shows by then.
 *
 * Whatever covers the conversation is closed. From Git, the sessions and New session no button
 * leads back: there `Start something new` in the list of projects shows the Start page, and the
 * same button on that page goes back to the open session. In a small window the list closes with
 * every press and has to be opened again. An older computer goes back with its Sessions button.
 */
class CodeWayBack {
    /** It began at a page without a way back of its own, or came to one. */
    var elsewhere = false
        private set
    /** `Start something new` was pressed for this way, so the Start page is no end of it. */
    private var opened = false
    private var started = false
    /** The list of projects there has no such button. */
    private var older = false
    private var sessions = 0

    /** @param session the session that the computer says is open. */
    fun next(screen: CodeScreen, session: String?): CodeWay {
        val list = screen.projects
        val new = list?.startNew
        return when {
            screen.conversation != null -> CodeWay.Here
            screen.start != null -> {
                started = opened
                // Without a session it leads nowhere else, and a request that waits there needs that page.
                if (!opened || session.isNullOrBlank() || screen.start.request != null) CodeWay.Here
                else press(new ?: screen.bar.projects.takeIf { list == null })
            }
            screen.elsewhere -> {
                elsewhere = true
                older = older || (list != null && new == null)
                when {
                    // The open session is one of another project than the computer shows now.
                    started -> CodeWay.None
                    // From New session the button shows every session first, and from there an older computer goes back.
                    older || (list == null && screen.bar.projects == null) -> press(screen.bar.agents.takeIf { ++sessions <= 2 })
                    else -> {
                        opened = opened || new != null
                        press(new ?: screen.bar.projects)
                    }
                }
            }
            // The list covers the page that this way began at.
            elsewhere && new != null -> {
                opened = true
                CodeWay.Press(new)
            }
            else -> {
                older = older || (elsewhere && list != null)
                press(list?.close ?: list?.let { screen.bar.projects } ?: screen.viewer?.back ?: screen.files?.close ?: screen.files?.let { screen.bar.files })
            }
        }
    }

    private fun press(button: UiElement?): CodeWay = button?.let(CodeWay::Press) ?: CodeWay.None
}

/** What has the page on the computer. It is another one as soon as a press did something there. */
fun CodeScreen.face(): List<Any?> = listOf(
    conversation != null, start != null, projects != null, files != null, viewer != null, review != null,
    more != null, terminal != null, gitMap != null, overview?.label,
)

/**
 * A page with something private on it, such as a terminal of its own, has the computer's window.
 * Then every look at the window and every press in it is refused with these words.
 */
fun keepsPrivate(refusal: String?) = refusal?.startsWith("Leave the private session") == true

/** What the computer shows in the conversation's place. */
fun codeElsewhere(screen: CodeScreen): String {
    val what = when {
        screen.overview != null -> if (screen.overview.label?.startsWith("New ") == true) "the page for a new session" else "your sessions"
        screen.gitMap != null -> "Git history"
        screen.projects != null -> "your projects"
        screen.viewer != null -> "a file"
        screen.files != null -> "this project’s files"
        screen.review != null -> REVIEW_CHANGES
        else -> "another part of Code"
    }
    return "Your computer is showing $what."
}

/**
 * The words on its page that wait there for a project.
 *
 * @param before whether one waited at the last look: in a small window the list of projects covers the Start page, and the request waits behind it.
 */
fun requestWaits(before: Boolean, screen: CodeScreen): Boolean = when {
    screen.start != null -> screen.start.request != null
    screen.conversation != null -> false
    else -> before
}

/** The Start page is behind the list of projects: its button leads away from it then, and drops what waits there. */
fun startIsBehind(projects: CodeProjects): Boolean = projects.startNew?.let { it.selected == true || it.checked == true } == true

/** The open session can come back to the front, and every part of its project is reached from there. */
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
