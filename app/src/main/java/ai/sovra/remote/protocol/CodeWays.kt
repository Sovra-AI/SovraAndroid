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

/** How the conversation comes back to the front on the computer. */
sealed interface CodeWay {
    data object Here : CodeWay
    data class Press(val button: UiElement) : CodeWay
    /** Ask the computer for this session, as Sessions does. */
    data class Open(val session: String) : CodeWay
    data object None : CodeWay
}

/** @param session the session the computer says is open, unless it was asked for already. */
fun wayToConversation(screen: CodeScreen, session: String?): CodeWay {
    if (screen.conversation != null || screen.start != null) return CodeWay.Here
    if (screen.elsewhere && !session.isNullOrBlank()) return CodeWay.Open(session)
    // From New session the button shows every agent first, and from there it goes back on an older
    // computer. A narrow window has no such button: there the way is to choose a project.
    val button = if (screen.elsewhere) screen.bar.agents
    else screen.projects?.close ?: screen.projects?.let { screen.bar.projects } ?: screen.viewer?.back ?: screen.files?.close ?: screen.files?.let { screen.bar.files }
    return button?.let(CodeWay::Press) ?: CodeWay.None
}

/** The open session is behind another page there, and can be asked for. */
private fun canComeBack(screen: CodeScreen, session: String?) = screen.elsewhere && !session.isNullOrBlank()

/** A project is open, and so there is something to open in it: also while its Git has the page there. */
fun hasProject(screen: CodeScreen, session: String?) =
    screen.bar.project != null || screen.bar.more != null || screen.bar.files != null || canComeBack(screen, session)

/** In a narrow window there the projects can stand before them. */
fun offersFiles(screen: CodeScreen, session: String?) =
    screen.files != null || screen.bar.files != null || (screen.projects != null && screen.bar.project != null) || canComeBack(screen, session)

fun offersMore(screen: CodeScreen, session: String?) = screen.more != null || screen.bar.more != null || canComeBack(screen, session)

fun offersReview(screen: CodeScreen, session: String?) = screen.review != null || screen.bar.review != null || canComeBack(screen, session)

/** Which page about Git the phone shows. */
sealed interface CodeGitPage {
    /** The app's own, for this project's folder. Nothing is pressed on the computer for it. */
    data class Own(val folder: String) : CodeGitPage
    /** What the computer's own page shows: for an older computer, or a folder that is not among its projects. */
    data object Mirror : CodeGitPage
    /** The computer has not told of its projects yet. */
    data object NotKnown : CodeGitPage
}

/** @param tooOld the computer cannot tell of its projects at all. */
fun codeGitPage(board: AgentBoard?, tooOld: Boolean, session: String?, project: String?): CodeGitPage {
    if (tooOld) return CodeGitPage.Mirror
    if (board == null) return CodeGitPage.NotKnown
    if (!board.gitAvailable) return CodeGitPage.Mirror
    val open = board.agents.firstOrNull { it.id == session }
    val folder = open?.let(board::folderOf) ?: board.projects.singleOrNull { it.name == project }?.folder
    return when {
        folder != null && board.projects.any { it.folder == folder } -> CodeGitPage.Own(folder)
        board.loading -> CodeGitPage.NotKnown
        else -> CodeGitPage.Mirror
    }
}
