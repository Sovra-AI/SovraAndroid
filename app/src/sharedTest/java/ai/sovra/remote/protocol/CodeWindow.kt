package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive

/** The session that is open in a [CodeWindow]. */
const val WINDOW_SESSION = "session-7"

internal fun placed(target: String, label: String?, role: String?, x: Double, y: Double, width: Double, height: Double) =
    UiElement(target, label, role, true, null, null, null, null, Bounds(x, y, width, height))

internal val codeRoot = placed("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0)

/**
 * The Code page of a current computer, as Sovra's own window behaves (`code_view.rs`): Git and the
 * sessions are pages of their own. To open a session there does not turn the page. `Start
 * something new` shows the Start page, and pressed on that page it goes back to the open session
 * and drops the request that waited. In a small window the list closes with every press.
 */
class CodeWindow(var page: Page = Page.Git, val small: Boolean = false, session: String? = WINDOW_SESSION, var request: String? = null, var listOpen: Boolean = false) {
    /** What has the page. The list of projects stands beside it, or covers it in a small window. */
    enum class Page { Session, Start, Git, Sessions, NewSession }

    val fake = FakeDesktop()
    /** The session belongs to the project that the page is about. */
    var ofProject = true
    /** The buttons that do nothing when they are pressed. */
    var dead = emptySet<String>()
    /** An older list of projects, without the button. */
    var older = false
    /** Its own terminal has the page: every look and every press is refused. */
    var private = false
    /** A step waits for an OK in the open session. */
    var asks: String? = null
    /** After a press the page stays as it was for this many looks. */
    var slow = 0
    private var due = 0
    private val open = mutableSetOf<String>()

    init {
        fake.codeSession = session
        fake.records = mapOf("agents" to Json.parseToJsonElement("""{"agents":[],"total":0,"needs_you":0,"working":0}"""))
        // It takes the session, and the page stays. The session's project is the one it is about then.
        fake.onAgent = { request ->
            if (request["act"]?.jsonPrimitive?.content == "open") {
                fake.codeSession = request["agent"]?.jsonPrimitive?.content
                ofProject = true
            }
            null
        }
        fake.onDeliver = { input ->
            if (input.target != null && input.target !in dead) press(input.target)
            if (input.key == "enter" && page == Page.Start) openFolder()
        }
        fake.onInspect = {
            if (private) throw FakeDesktop.Refusal("invalid_request", "Leave the private session, terminal or approval view on the computer before using this window from your phone.")
            if (due > 0 && --due == 0) draw()
        }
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

    /** The project in the folder that was typed: a request that waited starts a session in it. */
    private fun openFolder() {
        ofProject = request != null
        page = if (request != null) Page.Session else Page.Sessions
        if (request != null) fake.codeSession = "session-8"
        request = null
        draw()
    }

    /** Somebody at the computer goes to another page there. */
    fun show(page: Page, listOpen: Boolean = false) {
        this.page = page
        this.listOpen = listOpen
        draw()
    }

    fun draw() {
        fake.revision += 1
        val left = if (listOpen && !small) 260.0 else 0.0
        fun group(target: String, label: String, role: String = "Group") = placed(target, label, role, left, 50.0, 1200.0 - left, 700.0)
        val inSession = page == Page.Session
        val covered = listOpen && small
        fake.elements.clear()
        fake.elements += listOf(codeRoot, placed("projects", "Projects", "Button", 10.0, 10.0, 40.0, 30.0), placed("agents", "Sessions", "Button", 190.0, 10.0, 80.0, 30.0), placed("git-btn", "Git", "Button", 280.0, 10.0, 60.0, 30.0))
        if (inSession) fake.elements += listOf(
            placed("project", "Project Shop. Copy its folder path", "Button", 60.0, 10.0, 120.0, 30.0),
            placed("files-btn", "Files", "Button", 350.0, 10.0, 60.0, 30.0),
            placed("review-btn", REVIEW_BAR_LABEL, "Button", 420.0, 10.0, 120.0, 30.0),
            placed("more-btn", "More: AI model, saving, name", "Button", 550.0, 10.0, 60.0, 30.0),
        )
        if (!covered) fake.elements += when (page) {
            Page.Session -> listOf(
                placed("log", CODE_CONVERSATION, "Log", left, 50.0, 1200.0 - left, 600.0),
                placed("words", "The opening hours are on the page now.", "Article", left + 20, 70.0, 500.0, 30.0),
                placed("box", CODE_BOX_LABEL, "MultilineTextInput", left + 20, 700.0, 700.0, 40.0),
            ) + asks?.let { what ->
                listOf(
                    placed("step", "$what · Waiting for you", "ListItem", left + 20, 120.0, 700.0, 40.0),
                    placed("allow", "Allow: $what", "Button", left + 40, 200.0, 80.0, 36.0),
                    placed("decline", "Decline", "Button", left + 130, 200.0, 80.0, 36.0),
                    placed("instead", "Tell it what to do instead", "Button", left + 220, 200.0, 200.0, 36.0),
                )
            }.orEmpty()
            Page.Start -> listOfNotNull(
                group("start", CODE_START), placed("title", "What do you want to build?", "Heading", left + 20, 60.0, 400.0, 24.0),
                placed("folder", CODE_FOLDER_LABEL, "TextInput", left + 20, 200.0, 300.0, 30.0),
                request?.let { placed("request", "The helper starts on this as soon as you choose: “$it”", "Note", left + 20, 100.0, 400.0, 20.0) },
            )
            Page.Git -> listOf(group("git", GIT_MAP_GROUP, "ScrollView"))
            Page.Sessions -> listOf(group("all", "All sessions"))
            Page.NewSession -> listOf(group("fresh", "New session"))
        }
        if (listOpen) {
            fake.elements += listOf(placed("list", "Projects", "List", 0.0, 50.0, if (small) 1200.0 else 260.0, 700.0), placed("garden", "Show project Garden, 1 needs you, 3 saved", "Button", 10.0, 130.0, 190.0, 40.0))
            if (!older) fake.elements += placed("new", "Start something new", "Button", 10.0, 80.0, 190.0, 30.0)
        }
        if (inSession && "files-btn" in open) fake.elements += placed("files", "Files", "Group", 800.0, 50.0, 400.0, 600.0)
        if (inSession && "review-btn" in open) fake.elements += placed("review", REVIEW_CHANGES, "Group", 800.0, 50.0, 400.0, 600.0)
        if (inSession && "more-btn" in open) fake.elements += placed("more", "More for this project", "Group", 0.0, 50.0, 1200.0, 200.0)
    }

    fun client() = fake.client()
    fun screen() = checkNotNull(codeScreen(fake.snapshot()))
    val pressed get() = fake.delivered.map { it.target }
    /** How often it was asked for something that does not turn the page. */
    val asked get() = fake.requests.count { it == "agent" }
}
