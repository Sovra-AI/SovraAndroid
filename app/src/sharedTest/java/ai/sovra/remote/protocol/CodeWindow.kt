package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The session that is open in a [CodeWindow], one of the project Shop. */
const val WINDOW_SESSION = "session-7"

internal fun placed(target: String, label: String?, role: String?, x: Double, y: Double, width: Double, height: Double) =
    UiElement(target, label, role, true, null, null, null, null, Bounds(x, y, width, height))

internal val codeRoot = placed("root", CODE_WORKSPACE, "Group", 0.0, 0.0, 1200.0, 800.0)

/**
 * The Code page of a current computer, as Sovra's own window turns it (`code_view.rs`, `agents.rs`,
 * `git_map.rs`, `new_agent.rs` of SovraHarness 0.76): Git, the sessions and New session are pages of
 * their own. To open a session there does not turn the page. `Start something new` shows the Start
 * page, and pressed on that page it goes back to the open session, or to the sessions when that one
 * is not of the project in front. What waited on the Start page goes into the next conversation that
 * shows. In a small window the list of projects covers the page and closes with every press.
 *
 * @param listOpen null leaves it to the window, as long as nobody pressed Projects there.
 * @param request words from the chat that wait for a project.
 */
class CodeWindow(
    var page: Page = Page.Git, val small: Boolean = false, session: String? = WINDOW_SESSION, request: String? = null, var listOpen: Boolean? = false,
    private val large: Boolean = true, private val many: Boolean = true,
    /** The project in front there. Null shows every session. */
    var front: String? = SHOP,
    carried: Carried? = request?.let { Carried(it, sends = page == Page.Start) },
) {
    enum class Page { Session, Start, Git, Sessions, NewSession }

    /** What chat brought for a new project. Without words it only wants one, for a board or not. */
    data class Carried(val words: String, val sends: Boolean = true, val board: Boolean = false)

    val fake = FakeDesktop()
    var carried = carried
        private set
    val request get() = carried?.words
    /** Which project each session is one of. */
    val homes = mutableMapOf(WINDOW_SESSION to SHOP, "session-8" to GARDEN, "session-9" to SHOP)
    /** The words that were put in a session's message box, the ones that were sent there, and the sessions that got a board. */
    val boxes = mutableMapOf<String, String>()
    val sent = mutableMapOf<String, String>()
    val boards = mutableSetOf<String>()
    /** Every page that showed after something was pressed. */
    val turns = mutableListOf<Page>()
    /** Who opened the Start page that shows now. */
    var startBy = if (page == Page.Start) "person" else "nobody"
        private set
    /** The buttons that do nothing when they are pressed. */
    var dead = emptySet<String>()
    /** An older list of projects, without the button. */
    var older = false
    /** Its own terminal has the page: every look and every press is refused. */
    var private = false
    /** Another tab than Code shows there. */
    var away = false
    /** A step waits for an OK in the open session. */
    var asks: String? = null
    /** After a press the page stays as it was for this many looks. */
    var slow = 0
    private var due = 0
    /** A folder that is not there is made only after a question. */
    var asksToCreate = false
    private var missing: String? = null
    private var typed = ""
    private val open = mutableSetOf<String>()

    private var session: String?
        get() = fake.codeSession
        set(value) { fake.codeSession = value }
    private val ofProject get() = session?.let { front == null || homes[it] == front } ?: true
    val listShown get() = listOpen ?: (!small && page != Page.Start && many && (large || page != Page.Sessions))

    init {
        fake.codeSession = session
        fake.records = mapOf("agents" to Json.parseToJsonElement("""{"agents":[],"total":0,"needs_you":0,"working":0}"""))
        fake.onAgent = { request ->
            if (request["act"]?.jsonPrimitive?.content == "open") request["agent"]?.jsonPrimitive?.content?.let(::opened)
            null
        }
        fake.onDeliver = { input ->
            if (input.action == "type") typed = input.text.orEmpty()
            if (input.target != null && input.target !in dead) press(input.target, "phone")
            if (input.key == "enter" && page == Page.Start) openFolder(typed)
        }
        fake.onInspect = {
            if (private) throw FakeDesktop.Refusal("invalid_request", "Leave the private session, terminal or approval view on the computer before using this window from your phone.")
            if (due > 0 && --due == 0) draw()
        }
        draw()
    }

    private fun closeList() {
        if (small) listOpen = null
    }

    private fun showSessions() {
        carried = carried?.copy(sends = false)
        page = Page.Sessions
        closeList()
    }

    private fun showStart(by: String) {
        page = Page.Start
        startBy = by
        closeList()
    }

    /** Somebody presses a button there. */
    fun press(target: String, by: String = "person") {
        when (target) {
            "code-tab" -> away = false
            "projects" -> listOpen = !listShown
            "close" -> listOpen = false
            "new" -> if (page != Page.Start) showStart(by) else {
                carried = carried?.copy(sends = false)
                page = Page.Session
                closeList()
            }
            "keep" -> page = Page.Session
            // As there: every session first, and from there an older one goes back to the open one.
            "agents" -> if (page == Page.Sessions && ofProject && older) page = Page.Session else showSessions()
            "git-btn" -> {
                showSessions()
                page = Page.Git
            }
            "fresh-btn" -> {
                page = Page.NewSession
                closeList()
            }
            "garden", "shop" -> {
                front = if (target == "garden") GARDEN else SHOP
                if (page == Page.Git) closeList() else showSessions()
            }
            "here" -> openFolder(SUGGESTED)
            "create" -> missing?.let { startIn(it) }
            "cancel" -> missing = null
            "files-btn", "review-btn", "more-btn" -> if (!open.remove(target)) open += target
            else -> return
        }
        settle()
    }

    private fun openFolder(folder: String) {
        if (asksToCreate) missing = folder else startIn(folder)
        settle()
    }

    /** A request that waited starts a session in the folder. Without one its sessions show. */
    private fun startIn(folder: String) {
        missing = null
        front = folder.substringAfterLast('/')
        val waits = carried
        if (waits == null) return showSessions()
        session = NEW_SESSION
        homes[NEW_SESSION] = front.orEmpty()
        page = Page.Session
    }

    /** The phone's Open: nobody at the computer chose it, and so no page turns. */
    fun opened(id: String) {
        session = id
        front = homes[id]
        closeList()
        settle()
    }

    /** A person at the computer opens a session. */
    fun openedHere(id: String) {
        opened(id)
        show(Page.Session, listOpen)
    }

    /** Chat understood new work: its words, or nothing but the wish for a new project. */
    fun carry(words: String, board: Boolean = false) {
        carried = Carried(words, board = board)
        showStart("chat")
        settle()
    }

    /** Somebody at the computer goes to another page there. */
    fun show(page: Page, listOpen: Boolean? = false) {
        this.page = page
        this.listOpen = listOpen
        settle()
    }

    private fun settle() {
        if (page == Page.Session && !ofProject) page = Page.Sessions
        turns += page
        if (slow > 0) due = slow else draw()
    }

    fun draw() {
        if (page == Page.Session && !ofProject) page = Page.Sessions
        fake.revision += 1
        val list = listShown
        val left = if (list && !small) 260.0 else 0.0
        fun group(target: String, label: String, role: String = "Group") = placed(target, label, role, left, 50.0, 1200.0 - left, 700.0)
        val session = session
        val inSession = page == Page.Session && session != null
        fake.elements.clear()
        if (away) {
            fake.elements += listOf(placed("home", "Notes", "Group", 60.0, 0.0, 1140.0, 800.0), placed("code-tab", "Code", "Button", 0.0, 100.0, 60.0, 40.0))
            return
        }
        fake.elements += listOf(codeRoot, placed("projects", "Projects", "Button", 10.0, 10.0, 40.0, 30.0), placed("agents", "Sessions", "Button", 190.0, 10.0, 80.0, 30.0), placed("git-btn", "Git", "Button", 280.0, 10.0, 60.0, 30.0))
        if (inSession) fake.elements += listOf(
            placed("project", "Project ${homes[session]}. Copy its folder path", "Button", 60.0, 10.0, 120.0, 30.0),
            placed("files-btn", "Files", "Button", 350.0, 10.0, 60.0, 30.0),
            placed("review-btn", REVIEW_BAR_LABEL, "Button", 420.0, 10.0, 120.0, 30.0),
            placed("more-btn", "More: AI model, saving, name", "Button", 550.0, 10.0, 60.0, 30.0),
        )
        if (!(list && small)) fake.elements += when {
            inSession -> conversation(session, left)
            page == Page.Session || page == Page.Start -> start(left)
            page == Page.Git -> listOf(group("git", GIT_MAP_GROUP, "ScrollView"))
            page == Page.Sessions -> listOf(group("all", "All sessions"))
            else -> listOf(group("fresh", "New session"))
        }
        if (list) {
            fun row(target: String, name: String, y: Double) =
                placed(target, if (front == name) "Project $name, showing, 2 sessions" else "Show project $name, 1 needs you, 3 saved", "Button", 10.0, y, 190.0, 40.0)
            fake.elements += listOf(placed("list", "Projects", "List", 0.0, 50.0, if (small) 1200.0 else 260.0, 700.0), row("garden", GARDEN, 130.0), row("shop", SHOP, 180.0))
            if (!older) fake.elements += placed("new", "Start something new", "Button", 10.0, 80.0, 150.0, 30.0)
            if (small) fake.elements += placed("close", "Close", "Button", 170.0, 80.0, 60.0, 30.0)
        }
        if (inSession && "files-btn" in open) fake.elements += placed("files", "Files", "Group", 800.0, 50.0, 400.0, 600.0)
        if (inSession && "review-btn" in open) fake.elements += placed("review", REVIEW_CHANGES, "Group", 800.0, 50.0, 400.0, 600.0)
        if (inSession && "more-btn" in open) fake.elements += placed("more", "More for this project", "Group", 0.0, 50.0, 1200.0, 200.0)
    }

    /** What waited for a project goes into the conversation that is drawn. */
    private fun conversation(session: String, left: Double): List<UiElement> {
        carried?.let {
            if (it.board) boards += session
            if (it.words.isNotEmpty()) (if (it.sends) sent else boxes)[session] = it.words
        }
        carried = null
        return listOf(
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
    }

    private fun start(left: Double): List<UiElement> {
        val waits = carried
        val asking = waits?.sends == true
        fun line(target: String, label: String, y: Double, role: String = "Note") = placed(target, label, role, left + 20, y, 400.0, 20.0)
        fun button(target: String, label: String, y: Double) = placed(target, label, "Button", left + 20, y, 300.0, 30.0)
        return listOfNotNull(
            placed("start", CODE_START, "Group", left, 50.0, 1200.0 - left, 700.0),
            line("title", if (asking) "Where should this be saved?" else "What do you want to build?", 60.0, "Heading"),
            waits?.let {
                val words = when {
                    it.words.isEmpty() -> "Once it is saved, tell the helper what you want to make."
                    it.sends -> "The helper starts on this as soon as you choose: “${it.words}”"
                    else -> "Open a project to continue: “${it.words}”"
                }
                line("waiting", words, 100.0)
            },
            line("board", "For your Raspberry Pi 5 at pi@kitchen.local. You can change this under More.", 130.0).takeIf { waits?.board == true },
            placed("folder", if (asking) CODE_SAVE_FOLDER_LABEL else CODE_FOLDER_LABEL, "TextInput", left + 20, 200.0, 300.0, 30.0),
        ) + missing?.let {
            listOf(line("missing", "This folder doesn't exist. Create it? $it", 240.0, "Alert"), line("path", it, 260.0), button("create", "Create the folder", 290.0), button("cancel", "Cancel", 330.0))
        }.orEmpty() + if (!asking) emptyList() else listOfNotNull(
            line("place", "The new project will be saved in $SUGGESTED", 180.0),
            button("here", "Start here", 380.0).takeIf { missing == null },
            button("keep", "Keep working on Opening hours", 420.0).takeIf { session != null },
        )
    }

    fun client() = fake.client()
    fun screen() = checkNotNull(codeScreen(fake.snapshot()))
    val pressed get() = fake.delivered.map { it.target }
    /** How often it was asked for something that does not turn the page. */
    val asked get() = fake.requests.count { it == "agent" }

    companion object {
        const val SHOP = "Shop"
        const val GARDEN = "Garden"
        const val NEW_SESSION = "session-new"
        const val SUGGESTED = "/home/sam/Projects/bulbs"
    }
}

/**
 * The way to a [CodeWindow] on which something happens at a given request about its window, counted
 * from 0: somebody works there, an answer gets lost, or the connection goes.
 */
class CodeWire(private val window: CodeWindow) : PhoneTransport {
    private val inner = window.fake.transport()
    var count = 0
        private set
    /** Right before a request is carried out. */
    var before: (Int) -> Unit = {}
    /** The answer to this one is lost, after it was carried out. */
    var loses: Int? = null
    /** From this one on there is no connection. */
    var dies: Int? = null
    private val dead get() = dies?.let { count >= it } == true

    fun client(): RemoteClient {
        window.fake.paired = true
        return RemoteClient(this, desktopAddress)
    }

    override fun deviceId() = inner.deviceId()
    override suspend fun close() = Unit
    override suspend fun connect(address: PeerAddress): DesktopConnection {
        if (dead) throw TransportFailure(TransportFailureKind.Unreachable, "offline")
        val connection = inner.connect(address)
        return object : DesktopConnection by connection {
            override suspend fun request(json: String, replyWaitSeconds: UInt): String {
                val operation = Json.parseToJsonElement(json).jsonObject["operation"]?.jsonObject
                if (operation?.get("op")?.jsonPrimitive?.content != "control") return connection.request(json, replyWaitSeconds)
                if (dead) {
                    connection.close()
                    throw TransportFailure(TransportFailureKind.Closed, "gone")
                }
                val number = count++
                before(number)
                val reply = connection.request(json, replyWaitSeconds)
                if (loses == number) {
                    connection.close()
                    throw TransportFailure(TransportFailureKind.Timeout, "lost")
                }
                return reply
            }
        }
    }
}
