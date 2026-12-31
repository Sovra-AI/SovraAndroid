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
 * `files.rs`, `git_map.rs`, `live_output.rs`, `new_agent.rs` of SovraHarness 0.76): Git, the sessions
 * and New session are pages of their own. A session that a phone opens comes in front of them only on a
 * computer that [bringsOpened]. `Start something new` shows the Start
 * page, and pressed on that page it goes back to the open session, or to the sessions when that one
 * is not of the project in front. What waited on the Start page goes into the next conversation that
 * shows. In a small window the list of projects covers the page and closes with every press.
 *
 * On the page of a session the files, an open file, the pins of a board and the running page cover
 * the conversation in a small window. In a wide one the running page does when it was given all the
 * room, and a file or the pins do while the running page stands beside them. What covers it is still
 * there after a visit to another page, and in the next session. More, Review changes, where the project
 * runs and what waited for a project show only where the conversation does, and of the first three only
 * one does. In a very narrow window the bar has no room for Review changes, and it is in More.
 *
 * What a phone may not press there is refused with the computer's own words.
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
    /** So narrow that the bar has no button for Review changes. */
    private val tiny: Boolean = false,
) {
    enum class Page { Session, Start, Git, Sessions, NewSession }

    /** What has the place in the middle of a session's page: the conversation, or something that was opened over it. */
    enum class Pane { Chat, File, Pins }

    /** The running page: away, beside the conversation, or with all the room of a wide window. */
    enum class Live { Closed, Beside, Full }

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
    /** A step waits for an OK in the open session. [step] is its place there: the next one can ask the same. */
    var asks: String? = null
    var step = "step"
    /** How many steps before it did the same and are done. */
    var done = 0
    /** SovraHarness 0.78.2 and later: a session that a phone opens comes in front. An older window keeps its page. */
    var bringsOpened = false
    /** After a press the page stays as it was for this many looks. */
    var slow = 0
    private var due = 0
    /** A folder that is not there is made only after a question. */
    var asksToCreate = false
    private var missing: String? = null

    /** What stands in each box there, which of them has the keyboard, and whether all its words are marked. */
    private val written = mutableMapOf<String, String>()
    private var field: String? = null
    private var marked = false

    /** How often the phone connected anew. The computer calls every control by another name after each time. */
    private var connections = 0

    /** The files are open, the settings, the review or where it runs (by their button), and what has the middle. */
    var files = false
    var strip: String? = null
        private set
    /** Where the open project runs, when that is a board: `Pi 5 · pi@kitchen.local`. */
    var board: String? = null
    /** The list of boards is open. It shows only the names that contain what stands in its search box. */
    var picking = false
        private set
    /** A computer from before Review changes. */
    var knowsReview = true
    /** What the open session is called, over its conversation, and whether that is being typed there. */
    var name: String? = null
    var naming = false
        private set
    var pane = Pane.Chat
    var live = Live.Closed
    /** Where the project runs, while it does. Null while it does not. */
    var runs: String? = null
    /** Only a person may open that address, so the button there has it in its name. */
    var named = false
    /** The bar has a button that starts the project. A phone's press asks the helper to do it. */
    var starts: String? = null
    /** The open project is for a board, and its files have the drawing of the pins. */
    var pins = false
    /** What the phone pressed and may not. */
    val declined = mutableListOf<String>()
    /** How often the helper was asked to start the project. */
    var ran = 0
        private set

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
            val target = input.target?.let(::asDrawn)
            if (target in BOXES) field = target.also { marked = false }
            if (input.action == "type" || input.key == "backspace") field?.let {
                written[it] = (if (marked) "" else written[it].orEmpty().dropLast(if (input.key == null) 0 else 1)) + input.text.orEmpty()
            }
            marked = input.key == "secondary-a"
            if (target != null && target !in dead) press(target, "phone")
            if (input.key == "enter") enter()
            if (input.key == "escape" && picking) {
                picking = false
                draw()
            }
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
        strip = null
        closeList()
    }

    private fun showStart(by: String) {
        page = Page.Start
        startBy = by
        closeList()
    }

    /** What only a person at the computer may press. */
    private fun decline(target: String, by: String, words: String) {
        if (by != "phone") return
        declined += target
        throw FakeDesktop.Refusal("invalid_request", words)
    }

    /** The running page is seen there now, not behind something that was opened since. */
    private val liveInFront get() = live != Live.Closed && (!small || !(listShown || files || pane != Pane.Chat))

    /** Whatever was opened since comes first, and the running page makes room for it. */
    private fun settleLive() {
        if (page != Page.Session || live == Live.Closed) return
        when {
            small -> if (strip != null) live = Live.Closed
            files && !large -> live = Live.Closed
            strip != null || files || pane != Pane.Chat -> live = Live.Beside
        }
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
            "files-btn" -> files = !files
            "files-close" -> files = false
            "review-btn", "more-btn", "runs-on" -> strip = target.takeIf { it != strip }
            "more-review" -> strip = "review-btn"
            "review-close" -> strip = null
            "device" -> {
                picking = !picking
                written.remove("choices")
            }
            "rename" -> naming = true
            "save-name" -> {
                name = written["name-box"]
                naming = false
            }
            "cancel-name" -> naming = false
            "file", "pins" -> {
                pane = if (target == "file") Pane.File else Pane.Pins
                if (small) files = false
            }
            "pane-back", "pins-close" -> pane = Pane.Chat
            "see", "note-see" -> if (target == "see" && liveInFront) live = Live.Closed else {
                decline(target, by, "See your project running on the computer.")
                live = Live.Beside
                pane = Pane.Chat
                if (small || !large) files = false
                if (small) strip = null
                closeList()
            }
            "run" -> ran += 1
            "live-back", "live-close" -> live = Live.Closed
            "live-full" -> if (live == Live.Full) live = Live.Beside else {
                live = Live.Full
                pane = Pane.Chat
                files = false
                strip = null
                listOpen = null
            }
            "live-reload" -> Unit
            "live-browser" -> decline(target, by, "Open the page on the computer.")
            "live-stop" -> runs = null
            "live-start" -> {
                decline(target, by, "Start your project on the computer.")
                runs = "localhost:5173"
            }
            else -> return
        }
        settle()
    }

    /** The keyboard is in the box that was pressed last. What is typed for a board counts only with Enter. */
    private fun enter() {
        val at = field
        when {
            page == Page.Start -> return openFolder(written["folder"].orEmpty())
            at == "choices" && picking -> {
                // Without a name that fits there is nothing to take, and the list stays open.
                val taken = BOARDS.firstOrNull { it.contains(written[at].orEmpty(), ignoreCase = true) } ?: return
                picking = false
                board = taken.takeUnless { it == NO_BOARD }
            }
            at == "address" -> board = "${board?.substringBefore(" · ")} · ${written[at].orEmpty()}"
            else -> return
        }
        field = null
        settle()
    }

    /** The connection went, and the phone makes a new one with its next look. */
    fun connectsAnew() {
        fake.closeConnections()
        connections += 1
        draw()
    }

    private fun asDrawn(target: String) = target.substringAfterLast(':')

    private fun openFolder(folder: String) {
        if (asksToCreate) missing = folder else startIn(folder)
        settle()
    }

    /** A folder that is opened starts a session, which shows. A request that waited is sent in it. */
    private fun startIn(folder: String) {
        missing = null
        front = folder.substringAfterLast('/')
        changeTo(NEW_SESSION)
        homes[NEW_SESSION] = front.orEmpty()
        page = Page.Session
    }

    /** The running page is one of its session. What else is open stays so for the next one, and an empty place for a file covers it too. */
    private fun changeTo(id: String) {
        if (id == session) return
        session = id
        strip = null
        board = null
        naming = false
        live = Live.Closed
        runs = null
        pins = false
        if (pane == Pane.Pins) pane = Pane.Chat
    }

    /**
     * The phone's Open: nobody at the computer chose it, and so an older window turns no page. A newer
     * one does, but not over its own terminal or a request that waits for its project. It leaves no other tab for it.
     */
    fun opened(id: String) {
        changeTo(id)
        front = homes[id]
        closeList()
        if (bringsOpened && !private && carried == null) page = Page.Session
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

    /** Somebody at the computer closes the part that lies over the conversation. */
    fun closesPart() {
        strip = null
        draw()
    }

    /** Somebody at the computer goes to another page there. */
    fun show(page: Page, listOpen: Boolean? = false) {
        this.page = page
        this.listOpen = listOpen
        settle()
    }

    private fun settle() {
        if (page == Page.Session && !ofProject) page = Page.Sessions
        settleLive()
        turns += page
        if (slow > 0) due = slow else draw()
    }

    fun draw() {
        if (page == Page.Session && !ofProject) page = Page.Sessions
        fake.revision += 1
        settleLive()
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
        if (inSession) fake.elements += listOfNotNull(
            placed("project", "Project ${homes[session]}. Copy its folder path", "Button", 60.0, 10.0, 120.0, 30.0),
            placed("files-btn", "Files", "Button", 350.0, 10.0, 60.0, 30.0),
            placed("review-btn", REVIEW_BAR_LABEL, "Button", 420.0, 10.0, 120.0, 30.0).takeIf { !tiny && knowsReview },
            placed("more-btn", "More: AI model, saving, name", "Button", 550.0, 10.0, 60.0, 30.0),
            board?.let { placed("runs-on", "Runs on $it. Change where it runs", "Button", 690.0, 10.0, 140.0, 30.0) },
        )
        if (inSession && runs != null) fake.elements += placed("see", if (named) "$SEE_IT_RUNNING: http://$runs/menu" else SEE_IT_RUNNING, "Button", 620.0, 10.0, 60.0, 30.0).copy(checked = liveInFront)
        else if (inSession) starts?.let { fake.elements += placed("run", "$it this project", "Button", 620.0, 10.0, 60.0, 30.0) }
        if (!(list && small)) fake.elements += when {
            inSession -> ofSession(left)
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
        if (connections > 0) fake.elements.replaceAll { it.copy(target = "$connections:${it.target}") }
    }

    /** The page of a session from side to side. In a small window it has room for one of them. */
    private fun ofSession(left: Double): List<UiElement> {
        val middle: ((Double, Double) -> List<UiElement>)? = when {
            pane == Pane.Chat -> null
            // The conversation keeps its place beside it, where the running page does not take that.
            !small && live == Live.Closed -> { x, width -> editor(x, width, covers = false) }
            else -> { x, width -> editor(x, width, covers = true) }
        }
        val panes: List<(Double, Double) -> List<UiElement>> = when {
            small -> listOf(if (files) ::fileList else middle ?: if (live != Live.Closed) ::running else ::conversation)
            live == Live.Full -> listOf(::running)
            else -> listOfNotNull(
                ::fileList.takeIf { files }, middle, ::conversation.takeIf { middle == null || live == Live.Closed }, ::running.takeIf { live != Live.Closed },
            )
        }
        val width = (1200.0 - left) / panes.size
        return panes.flatMapIndexed { at, pane -> pane(left + at * width, width) }
    }

    private fun fileList(x: Double, width: Double) = listOfNotNull(
        placed("files", "Files", "Group", x, 50.0, width, 700.0),
        placed("files-close", "Close", "Button", x + width - 60, 55.0, 50.0, 30.0).takeIf { small },
        placed("pins", "Pins of the Raspberry Pi 5", "Button", x + 10, 90.0, width - 20, 30.0).takeIf { pins },
        placed("file", "Open index.html", "Button", x + 10, 130.0, width - 20, 30.0),
    )

    private fun editor(x: Double, width: Double, covers: Boolean) = listOfNotNull(
        placed("viewer", "File viewer", "Group", x, 50.0, width, 700.0).takeIf { pane == Pane.File },
        placed("text", "index.html\n<h1>Shop</h1>", "Code", x + 10, 100.0, width - 20, 600.0).takeIf { pane == Pane.File },
        // The drawing of the pins has no name of its own there.
        placed("pins-close", "Close the pins", "Button", x + width - 100, 55.0, 30.0, 30.0).takeIf { pane == Pane.Pins },
        placed("pane-back", "Back to the conversation", "Button", x + width - 60, 55.0, 50.0, 30.0).takeIf { covers },
    )

    private fun running(x: Double, width: Double): List<UiElement> {
        val names = listOfNotNull(
            ("live-back" to "Show the chat").takeIf { small },
            ("live-reload" to "Load the page again").takeIf { runs != null },
            ("live-browser" to "Open this page in your own browser").takeIf { runs != null },
            ("live-stop" to "Stop the project").takeIf { runs != null },
            ("live-start" to "Start: npm run dev").takeIf { runs == null },
            ("live-full" to if (live == Live.Full) "Make the page smaller and show the chat beside it" else "Give the page all the room").takeIf { !small },
            ("live-close" to "Close the page. The project keeps running.").takeIf { !small },
        )
        return listOf(
            placed("live", LIVE_OUTPUT_GROUP, "Group", x, 50.0, width, 700.0),
            placed("live-heading", runs ?: "Your project", "Heading", x + 10, 55.0, 100.0, 20.0),
            placed("live-status", if (runs != null) "Running" else "Stopped", "Status", x + 110, 55.0, 60.0, 20.0),
        ) + names.mapIndexed { at, (target, label) -> placed(target, label, "Button", x + 10 + at * 40, 80.0, 36.0, 30.0) }
    }

    /** What waited for a project goes into the message box that is drawn, and not before one is. */
    private fun conversation(x: Double, width: Double): List<UiElement> {
        carried?.let {
            val session = checkNotNull(session)
            if (it.board) boards += session
            if (it.words.isNotEmpty()) (if (it.sends) sent else boxes)[session] = it.words
        }
        carried = null
        val top = if (strip != null) 250.0 else 50.0
        return listOfNotNull(
            name?.let { placed("name", it, "Heading", x, 42.0, 200.0, 6.0) }.takeIf { !naming },
            name?.let { placed("rename", "Rename $it", "Button", x + 200, 42.0, 30.0, 6.0) }.takeIf { !naming },
            placed("name-box", "Session name", "TextInput", x, 42.0, 200.0, 6.0).takeIf { naming },
            placed("save-name", "Save name", "Button", x + 200, 42.0, 30.0, 6.0).takeIf { naming },
            placed("cancel-name", "Cancel", "Button", x + 230, 42.0, 30.0, 6.0).takeIf { naming },
            placed("more", "More for this project", "Group", x, 50.0, width, 200.0).takeIf { strip == "more-btn" },
            placed("more-review", REVIEW_BAR_LABEL, "Button", x + 130, 90.0, 120.0, 30.0).takeIf { strip == "more-btn" && tiny && knowsReview },
            placed("connect", "Where this project runs", "Group", x, 50.0, width, 200.0).takeIf { strip == "runs-on" },
            placed("device", WHERE_RUNS_COMBO, "ComboBox", x + 10, 100.0, 180.0, 30.0).copy(expanded = picking).takeIf { strip == "runs-on" },
            placed("address", WHERE_RUNS_ADDRESS, "TextInput", x + 200, 100.0, 180.0, 30.0).takeIf { strip == "runs-on" },
            placed("choices", PICKER_SEARCH_LABEL, "TextInput", x + 10, 135.0, 180.0, 30.0).takeIf { strip == "runs-on" && picking },
            placed("review", REVIEW_CHANGES, "Group", x, 50.0, width, 200.0).takeIf { strip == "review-btn" },
            placed("review-close", REVIEW_CLOSE, "Button", x + width - 40, 55.0, 30.0, 30.0).takeIf { strip == "review-btn" },
            placed("log", CODE_CONVERSATION, "Log", x, top, width, 650 - top),
            placed("words", "The opening hours are on the page now.", "Article", x + 20, top + 20, width - 60, 30.0),
            placed("note", "Your project is running at $runs.", "Status", x + 20, 655.0, width / 2, 30.0).takeIf { runs != null && live == Live.Closed },
            placed("note-see", if (named) "$SEE_IT_RUNNING: http://$runs/menu" else SEE_IT_RUNNING, "Button", x + width / 2 + 30, 655.0, 80.0, 30.0).takeIf { runs != null && live == Live.Closed },
            placed("box", CODE_BOX_LABEL, "MultilineTextInput", x + 20, 700.0, width - 60, 40.0),
        ) + asks?.let { what ->
            List(done) { placed("done-$it", "$what · Done", "ListItem", x + 20, top + 52 + it * 4, width - 60, 4.0) } + listOf(
                placed(step, "$what · Waiting for you", "ListItem", x + 20, top + 70, width - 60, 40.0),
                placed("allow", "Allow: $what", "Button", x + 40, top + 150, 80.0, 36.0),
                placed("decline", "Decline", "Button", x + 130, top + 150, 80.0, 36.0),
                placed("instead", "Tell it what to do instead", "Button", x + 220, top + 150, 100.0, 36.0),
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
    val pressed get() = fake.delivered.map { it.target?.let(::asDrawn) }
    /** How often it was asked to do something for a session, such as to open it. */
    val asked get() = fake.requests.count { it == "agent" }

    companion object {
        const val SHOP = "Shop"
        const val GARDEN = "Garden"
        const val NEW_SESSION = "session-new"
        const val SUGGESTED = "/home/sam/Projects/bulbs"
        const val NO_BOARD = "No board: just this computer"

        /** The list of boards, as the computer has it (`devices.rs`). A project shows its exact model, which is in no list. */
        val BOARDS = listOf(
            NO_BOARD, "Raspberry Pi", "Raspberry Pi Pico", "BeagleBone Black", "Other BeagleBoard (AI-64, BeaglePlay, BeagleY-AI)", "NVIDIA Jetson",
            "Orange Pi, Radxa or Rock Pi", "ESP32 or ESP8266 (MicroPython)", "Arduino", "Another Linux computer",
        )
        private val BOXES = setOf("folder", "choices", "address", "name-box")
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
