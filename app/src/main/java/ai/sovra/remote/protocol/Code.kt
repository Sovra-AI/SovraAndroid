/*
 * Reads Sovra's Code page out of an Inspect snapshot so the phone can show it natively:
 * the Start page, the projects, the conversation with the helper (requests, replies, each
 * step with its change or output, questions, the plan, what it is doing now), the message
 * box, the files and the open file. Pure, and based on roles and names only; never parses
 * target IDs. The names are Sovra's contract: SovraHarness `docs/remote-control.md`,
 * "Code on a phone", with real observations in `src/test/resources/fixtures/code/`.
 */
package ai.sovra.remote.protocol

const val CODE_WORKSPACE = "Code workspace"
const val CODE_CONVERSATION = "Code conversation"
const val CODE_BOX_LABEL = "Describe your next code change"
const val CODE_FOLDER_LABEL = "Folder path, for example ~/Projects/my-app"
/** The same box while the Start page asks where a new project should be saved. */
const val CODE_SAVE_FOLDER_LABEL = "Folder for the new project"
const val CODE_START = "Start a project"
const val CODE_PROJECT_SEARCH_LABEL = "Find a session or project"
private val PROJECT_SEARCH_LABELS = setOf(CODE_PROJECT_SEARCH_LABEL, "Find an agent or project", "Find a Code session")
const val CODE_FILE_SEARCH_LABEL = "Find a file by name"
private const val PLAN = "Plan"
private const val CREATE_PROMPT = "This folder doesn't exist. Create it? "
private const val PROJECTS = "Projects"
private const val FILES = "Files"
private const val VIEWER = "File viewer"
// Code mirrors desktop accessibility labels. Older computers still call sessions "agents".
private val SESSION_PAGES = listOf("All sessions", "New session", "All agents", "New agent")
private const val MODES = "How much the helper may do"
private const val MORE = "More for this project"
private const val CONNECT = "Where this project runs"
private const val GOAL = "Goal"
private const val SEPARATOR = " · "
private const val CHANGE_PREFIX = "Changes to "
private const val CHANGE_CUT = "More lines changed than are shown here."
private const val WAITING_SENDS = "The helper starts on this as soon as you choose: “"
private const val SAVE_PLACE_PREFIX = "The new project will be saved in "
private const val START_HERE = "Start here"
private val START_TITLES = setOf("What do you want to build?", "Where should this be saved?")
private const val WAITING_DRAFT = "Open a project to continue: “"
private const val ASKING = "Waiting for you"
private const val REWIND = "Go back to before this request"
private const val INSTEAD = "Tell it what to do instead"
private const val OWN_ANSWER = "Type your own answer"
private const val SEND_ANSWERS = "Send answers"
private const val ALWAYS = "Always allow: "
private const val CLOSE_SETTINGS_LABEL = "Close More"
private const val MODE_BUTTON_SUFFIX = ". Choose how much the helper asks before it acts"
/** Names from SovraHarness `docs/remote-control.md`: the chat model and the Code model's list. */
const val NO_CHAT_MODEL = "No chat model yet"
const val CHAT_MODELS = "Chat models"
private const val SEARCH_CHAT_MODELS = "Search chat models"
private const val CHAT_MODEL_VIEWPORT = "Chat model choices"
const val NO_MATCHING_MODELS = "No matching models. Try another name."
const val CHANGE_CHAT_SUFFIX = ". Change the chat model"
const val CANCEL_MODEL_CHANGE = "Cancel change"
const val NO_OTHER_MODELS = "No other models are listed yet."
const val CODE_MODELS = "Code session models"
const val CHANGE_CODE_MODEL = "Change the Code model"
const val SHOW_MORE_MODELS = "Show more models"
const val SETTING_MODEL = "Code session model"
const val CHAT_MODEL = "Use the chat model"
/** Ends a name or text Sovra had to cut. */
private const val CUT_MARK = '…'

private val readingOrder = compareBy<UiElement>({ it.bounds.y }, { it.bounds.x })

private fun UiElement.named() = label?.trim().orEmpty()

/** A visible part of the page with this role and exactly this name. */
private fun part(elements: List<UiElement>, role: String, name: String): UiElement? =
    elements.firstOrNull { it.visible && it.role == role && it.label == name && it.bounds.width > 0 && it.bounds.height > 0 }

/**
 * Whether `element` belongs to a scrolling part of the page whose frame is `frame`.
 * Sovra reports where an element would be without clipping, so what has scrolled out of
 * a frame overlaps whatever is drawn above or below it. What is on screen belongs to the
 * frame it overlaps; what is not on screen belongs to it when it is in the frame's column
 * and wholly above or below the frame (inside it, it would have been on screen).
 */
internal fun within(frame: UiElement, element: UiElement): Boolean {
    if (element === frame) return false
    return across(frame, element) && (if (element.visible) down(frame, element) else !down(frame, element))
}

/** Shares the frame's column. */
private fun across(frame: UiElement, element: UiElement): Boolean {
    val f = frame.bounds
    val b = element.bounds
    return b.x < f.x + f.width && f.x < b.x + b.width
}

/** Overlaps the frame from top to bottom by more than a hairline: touching its edge is outside it. */
private fun down(frame: UiElement, element: UiElement): Boolean {
    val f = frame.bounds
    val b = element.bounds
    return b.y < f.y + f.height - 1 && f.y + 1 < b.y + b.height
}

/**
 * Whether `element` is on the Code page at all. The page holds scrolling parts of its own,
 * so what is not on screen may sit anywhere in its column; what is on screen overlaps it
 * (Sovra's window bar and sidebar do not).
 */
private fun onPage(root: UiElement, element: UiElement): Boolean =
    element !== root && across(root, element) && (!element.visible || down(root, element))

/** One line of a change: `+` added, `−` removed, a space unchanged, `⋯` lines left out. */
data class ChangeLine(val mark: Char, val text: String)

/** What the helper changed in one file. */
data class CodeChange(
    val path: String,
    val lines: List<ChangeLine>,
    /** More lines changed than Sovra keeps, or the text was too long to send whole. */
    val more: Boolean,
) {
    val added get() = lines.count { it.mark == '+' }
    val removed get() = lines.count { it.mark == '−' }
}

/** Reads a change as Sovra says it: `Changes to <path>`, then one marked line per row. */
fun parseChange(label: String): CodeChange? {
    val rows = label.split('\n')
    val path = rows.first().takeIf { it.startsWith(CHANGE_PREFIX) }?.removePrefix(CHANGE_PREFIX) ?: return null
    var more = false
    val lines = mutableListOf<ChangeLine>()
    rows.drop(1).forEachIndexed { index, row ->
        val last = index == rows.size - 2
        when {
            row == CHANGE_CUT -> more = true
            last && row.endsWith(CUT_MARK) && row.firstOrNull() !in setOf('+', '−', ' ', '⋯') -> more = true
            row.isEmpty() -> lines += ChangeLine(' ', "")
            else -> lines += ChangeLine(row[0], row.drop(2))
        }
    }
    if (label.endsWith(CUT_MARK) && !label.endsWith(CHANGE_CUT)) more = true
    return CodeChange(path, lines, more)
}

/** An answer the phone can give by pressing it on the computer. */
data class CodeAnswer(val label: String, val element: UiElement)

/**
 * Something the helper asks before it goes on: a short heading, the question, its answers.
 * `own` opens a box on the computer to answer in your own words; `sendAnswers` sends the
 * answers picked when several questions are answered together.
 */
data class CodeQuestion(
    val heading: String?,
    val text: String,
    val options: List<CodeAnswer>,
    val skip: UiElement?,
    val own: UiElement? = null,
    val sendAnswers: UiElement? = null,
)

/** The box Sovra opens under a waiting card for words of your own, with its Send and Cancel. */
data class CodeReply(val box: UiElement, val send: UiElement?, val cancel: UiElement?)

/** One thing in the conversation, in the order it happened. */
sealed interface CodeEntry {
    val id: String

    /** What you asked for. `rewind` puts the files and the conversation back to before it. */
    data class Request(override val id: String, val text: String, val rewind: UiElement? = null) : CodeEntry

    /** What the helper wrote back, as Markdown. */
    data class Reply(override val id: String, val text: String) : CodeEntry

    /** One step of the helper's work: a look, a change to a file, a command. */
    data class Step(
        val element: UiElement,
        /** `Edit src/app.js` */
        val what: String,
        /** `Done`, `Running`, `Waiting for you`… as Sovra says it. */
        val state: String,
        /** Whether its change or output is open on the computer; null when there is none. */
        val open: Boolean?,
        /** What a finished step came back with: `3 lines`. */
        val hint: String?,
        /** Why it asks, was refused or failed. */
        val note: String?,
        val output: String?,
        val changes: List<CodeChange>,
        /** Allow, Always allow, Allow all edits, Decline: only while it waits for you. */
        val answers: List<CodeAnswer>,
        val question: CodeQuestion?,
        /** `Tell it what to do instead`: declines, and opens a box for what to do. */
        val instead: UiElement? = null,
        /** The box open under this step's card, if any. */
        val reply: CodeReply? = null,
        /** Disclosure controls never approve a step. Older computers show all options at once. */
        val details: CodeAnswer? = null,
        val moreChoices: UiElement? = null,
    ) : CodeEntry, CodeReview {
        // Several steps can reuse "Allow all edits". Recheck the card, including its
        // file changes, on the fresh inspection used for every click and stale retry.
        override fun matches(snapshot: InspectResult, button: UiElement, label: String?): Boolean {
            val current = codeScreen(snapshot)?.conversation?.waiting ?: return false
            if (button.label != label || current.id != id || current.element.label != element.label ||
                current.note != note || current.changes != changes || current.output != output
            ) return false
            val question = current.question
            return current.answers.any { it.element == button } || current.details?.element == button ||
                current.moreChoices == button || current.instead == button ||
                question?.options?.any { it.element == button } == true || question?.skip == button ||
                question?.own == button || question?.sendAnswers == button
        }

        override val id get() = element.target
        val change get() = changes.firstOrNull()
        val waiting get() = state == ASKING || answers.isNotEmpty() || question != null
        val running get() = state.startsWith("Running")
        val failed get() = state == "Didn't work" || state == "Blocked" || state == "Declined"
        /** Sovra refused it by itself; its note says why ("Not allowed: …"). */
        val refused get() = state == "Blocked" || note?.startsWith(NOT_ALLOWED) == true
        /** There is a change or output to open, and it is not open yet. */
        val canOpen get() = open == false
    }

    /** How a turn ended or what it changed: `Changed 2 files · +10 −3`. */
    data class Note(override val id: String, val text: String, val problem: Boolean) : CodeEntry
}

data class PlanItem(val id: String, val text: String, val state: String) {
    val done get() = state == "Done"
    val doing get() = state == "Doing now"
    val dropped get() = state == "Dropped"
}

/** What the helper is doing right now. */
data class CodeWorking(val headline: String, val elapsed: String?, val details: List<String>)

data class CodeConversation(
    /** The conversation's frame on the computer, for scrolling it. */
    val area: UiElement,
    val entries: List<CodeEntry>,
    val plan: List<PlanItem>,
    val working: CodeWorking?,
) {
    /** The step that is waiting for an answer, if any: it goes to the front of the screen. */
    val waiting get() = entries.filterIsInstance<CodeEntry.Step>().lastOrNull { it.waiting }
}

/** One of a few choices, with whether it is the chosen one. */
/** How a step Sovra refused by itself starts its note. */
const val NOT_ALLOWED = "Not allowed:"

/**
 * What a mode means, without its name said twice: an older computer names a choice
 * "Auto: Auto: runs every step…". The same as on iPhone.
 */
fun modeMeaning(label: String, meaning: String): String {
    var text = meaning.trim()
    val repeated = "$label:"
    while (label.isNotEmpty() && text.lowercase().startsWith(repeated.lowercase())) text = text.drop(repeated.length).trim()
    return text
}

/** A mode named `<choice>: <what it means>`. */
internal fun modeChoice(name: String, element: UiElement): CodeChoice {
    val label = name.substringBefore(": ")
    val meaning = modeMeaning(label, name.substringAfter(": ", "")).takeIf { it.isNotEmpty() }
    return CodeChoice(label, element, element.checked == true, meaning)
}

data class CodeChoice(val label: String, val element: UiElement, val chosen: Boolean, /** What it means, when Sovra says. */ val meaning: String? = null)

/** The message box under the conversation and what sits around it. */
data class CodeComposer(
    val box: UiElement?,
    val send: UiElement?,
    val stop: UiElement?,
    val undo: UiElement?,
    /** How much the helper asks before it acts, in Sovra's word: `Ask first`. */
    val mode: String?,
    /** The button that names it; pressing it opens or closes the list of choices. */
    val modeButton: UiElement?,
    /** The choices, while that list is open on the computer. */
    val modes: List<CodeChoice>,
    /** The model and how much it thinks; pressing it opens More. */
    val setup: UiElement?,
) {
    val working get() = stop != null
}

/** The row along the top of Code. */
data class CodeBar(
    /** The open project's name, when one is open. */
    val project: String?,
    val projects: UiElement?,
    /** Shows every agent, and goes back when they are showing. Absent in a narrow window and on an older computer. */
    val agents: UiElement?,
    /** An older computer's way to the Start page; a newer one has `Start something new` in the projects list. */
    val newProject: UiElement?,
    val files: UiElement?,
    val more: UiElement?,
    /** `Run` or `Build & run`, when Sovra knows how to start this project. */
    val run: CodeAnswer?,
    val deploy: CodeAnswer?,
)

/** Where a new piece of work begins: a request waiting for its project, or nothing yet. */
data class CodeStart(
    /** The page itself: it scrolls in a small Sovra window. */
    val frame: UiElement,
    val hint: String?,
    /** The request typed in chat that is waiting for a project. */
    val request: String?,
    /**
     * Whether choosing a project sends it at once (otherwise it becomes a draft). Sovra
     * then asks where the new project should be saved, with a folder already suggested.
     */
    val sends: Boolean,
    /** `Keep working on <project>`: one press sends the request there. */
    val keepWorking: CodeAnswer?,
    /** The box a folder's path is typed into; Enter opens it. */
    val folder: UiElement?,
    /** The folder that box holds while Sovra asks where to save: its suggestion, or what someone typed. */
    val suggested: String?,
    /** `Start here`: starts in the folder the box holds. */
    val startHere: CodeAnswer?,
    val review: CodeFolderReview? = null,
)

sealed interface CodeReview {
    fun matches(snapshot: InspectResult, button: UiElement, label: String?): Boolean
}

data class CodeFolderReview(val folder: String, val request: String?, val create: UiElement, val cancel: UiElement) : CodeReview {
    /** An identical button can belong to an entirely different folder after a refresh. */
    override fun matches(snapshot: InspectResult, button: UiElement, label: String?): Boolean {
        val current = codeScreen(snapshot)?.start?.review ?: return false
        return current.folder == folder && current.request == request && button.label == label &&
            (button == current.create || button == current.cancel)
    }
}

data class CodeProject(val title: String, val element: UiElement, val working: Boolean, val archived: Boolean, val open: Boolean, val remove: UiElement?)

data class CodeProjects(
    val list: UiElement,
    val rows: List<CodeProject>,
    val search: UiElement?,
    val recent: CodeChoice?,
    val archived: CodeChoice?,
    val close: UiElement?,
    val startNew: UiElement?,
    /** The new rail shows projects above agents. Older computers only had Resume rows. */
    val separateProjects: Boolean,
)

data class CodeFile(val name: String, val element: UiElement, val folder: Boolean, val depth: Int, val open: Boolean)

data class CodeFiles(
    val frame: UiElement,
    val rows: List<CodeFile>,
    /** `2 changed by the helper`: pressing it lists them. */
    val changed: CodeChoice?,
    val changes: List<CodeAnswer>,
    val search: UiElement?,
    val close: UiElement?,
    /** Something Sovra says in the pane: `This folder is empty.` */
    val problem: String?,
)

/** A file's text as Sovra sent it. */
data class CodeDocument(val path: String, val text: String, /** Only the start was sent. */ val more: Boolean)

data class CodeViewer(
    val frame: UiElement,
    /** The files open in tabs; the chosen one is showing. */
    val tabs: List<CodeChoice>,
    val closeTab: UiElement?,
    val document: CodeDocument?,
    val change: CodeChange?,
    /** A picture Sovra shows that a phone cannot: `plan.svg, a drawing`. */
    val drawing: String?,
    /** Switches between the file and what the helper changed in it, named for where it goes. */
    val switchBody: CodeAnswer?,
    /** Switches between a page or picture and its text. */
    val switchSource: CodeAnswer?,
    /** Back to the conversation, where the viewer took its place. */
    val back: UiElement?,
) {
    val empty get() = document == null && change == null && drawing == null
}

/** Everything the computer shows of Code right now. */
data class CodeScreen(
    val root: UiElement,
    val bar: CodeBar,
    /** What Sovra is busy with above the page: `Opening your sessions…` */
    val busy: String?,
    val problem: String?,
    val retry: UiElement?,
    val start: CodeStart?,
    /** The computer shows every agent, or is asking what a new one should do, in the conversation's place. */
    val overview: UiElement?,
    val projects: CodeProjects?,
    val conversation: CodeConversation?,
    val composer: CodeComposer?,
    val files: CodeFiles?,
    val viewer: CodeViewer?,
    /** The project's settings, when open on the computer. */
    val more: UiElement?,
    /** Where a board project runs, when open on the computer. */
    val connect: UiElement?,
    val goal: UiElement?,
    /** Sovra reported only part of the page (a very long conversation). */
    val partial: Boolean,
    /** The goal the open agent works toward, read from that group. */
    val goalCard: CodeGoal? = null,
    /** Sovra asks whether new goal words join the current goal or start a separate one. */
    val goalChoice: CodeGoalChoice? = null,
)

/** The goal's state, as its `Status` names it. */
enum class GoalState { Active, Paused, Met }

/**
 * The goal the open agent works toward, and the buttons its state allows.
 *
 * @property objective the goal in the person's words.
 * @property status `Goal active: <objective>`, as Sovra says it.
 */
data class CodeGoal(val state: GoalState, val objective: String, val status: String, val pause: UiElement?, val resume: UiElement?, val clear: UiElement?)

private val GOAL_STATES = listOf("Goal active: " to GoalState.Active, "Goal paused: " to GoalState.Paused, "Goal met: " to GoalState.Met)

private fun codeGoal(group: UiElement, inside: List<UiElement>): CodeGoal? {
    val members = inside.filter { it !== group && it.visible && contains(group, it) }
    for (element in members) {
        if (element.role != "Status" && element.role != null) continue
        val status = element.named()
        val (prefix, state) = GOAL_STATES.firstOrNull { status.startsWith(it.first) } ?: continue
        val objective = status.removePrefix(prefix).trim()
        if (objective.isEmpty()) continue
        return CodeGoal(state, objective, status, button(members, "Pause goal"), button(members, "Resume goal"), button(members, "Clear goal"))
    }
    return null
}

/** Asked when a session already has a goal. */
const val GOAL_CHOICE = "This session already has a goal. Add these words to it, or start them as a separate goal?"
private const val LEGACY_GOAL_CHOICE = "This agent already has a goal. Add these words to it, or start them as a separate goal?"

/** @property words the new words, as Sovra shows them. */
data class CodeGoalChoice(val words: String?, val add: UiElement, val separate: UiElement?, val cancel: UiElement?)

private fun codeGoalChoice(group: UiElement, inside: List<UiElement>): CodeGoalChoice? {
    val members = inside.filter { it !== group && it.visible && contains(group, it) }
    val add = button(members, "Add these words to its current goal") ?: return null
    val words = members.firstOrNull { it.role != "Button" && !it.label.isNullOrBlank() && it.named() != group.named() }?.named()
    return CodeGoalChoice(words, add, button(members, "Start these words as a separate goal"), button(members, "Cancel and keep the words in the box"))
}

/** Whether the computer is showing Code. */
fun showsCode(snapshot: InspectResult): Boolean = part(snapshot.elements, "Group", CODE_WORKSPACE) != null

private fun splitState(label: String): Pair<String, String> {
    val at = label.lastIndexOf(SEPARATOR)
    return if (at < 0) label to "" else label.substring(0, at) to label.substring(at + SEPARATOR.length)
}

private fun button(elements: List<UiElement>, name: String) = part(elements, "Button", name)

private fun conversation(area: UiElement, all: List<UiElement>): CodeConversation {
    val members = all.filter { within(area, it) && it.bounds.width > 0 && it.bounds.height > 0 }.sortedWith(readingOrder)
    val planList = members.firstOrNull { it.role == "List" && it.label == PLAN }
    val status = members.firstOrNull { it.role == "Status" && !it.label.isNullOrBlank() }
    val inPlan = planList?.let { list -> members.filter { it !== list && contains(list, it) } }.orEmpty()
    val inStatus = status?.let { card -> members.filter { it !== card && contains(card, it) } }.orEmpty()
    val aside = (inPlan + inStatus + listOfNotNull(planList, status)).toSet()

    val entries = mutableListOf<CodeEntry>()
    // Each request's "go back" button sits beside it, a little lower than a tall bubble's top.
    val rewinds = members.filter { it.role == "Button" && it.label == REWIND }
    fun rewindOf(request: UiElement) = rewinds.firstOrNull {
        val middle = it.bounds.y + it.bounds.height / 2
        it.bounds.x < request.bounds.x && middle >= request.bounds.y && middle <= request.bounds.y + request.bounds.height
    }
    // The step being read: everything that follows it and is not left of it is part of it.
    var step: CodeEntry.Step? = null
    var asked: String? = null
    var own: UiElement? = null
    var sendAnswers: UiElement? = null
    // The open box's Send and Cancel can sit a little above the box itself.
    var replySend: UiElement? = null
    var replyCancel: UiElement? = null
    val options = mutableListOf<CodeAnswer>()
    fun close() {
        val current = step ?: return
        val question = asked?.let { text ->
            val heading = text.substringBefore(": ", "").takeIf { h -> h.isNotEmpty() && options.all { it.label.startsWith("$h: ") || it.label == "Skip" } }
            CodeQuestion(
                heading = heading,
                text = if (heading != null) text.removePrefix("$heading: ") else text,
                options = options.filter { it.label != "Skip" }.map { if (heading != null) it.copy(label = it.label.removePrefix("$heading: ")) else it },
                skip = options.firstOrNull { it.label == "Skip" }?.element,
                own = own,
                sendAnswers = sendAnswers,
            )
        }
        val reply = current.reply?.copy(send = replySend, cancel = replyCancel)
        entries[entries.lastIndexOf(current)] = current.copy(question = question, reply = reply)
        step = null
        asked = null
        own = null
        sendAnswers = null
        replySend = null
        replyCancel = null
        options.clear()
    }
    fun update(change: (CodeEntry.Step) -> CodeEntry.Step) {
        val current = step ?: return
        val next = change(current)
        entries[entries.lastIndexOf(current)] = next
        step = next
    }
    for (element in members) {
        if (element in aside) continue
        val name = element.named()
        if (name.isEmpty()) continue
        val ofStep = step?.let { element.bounds.x >= it.element.bounds.x - 0.5 } == true
        when (element.role) {
            "Comment" -> { close(); entries += CodeEntry.Request(element.target, name, rewindOf(element)) }
            "Article" -> { close(); entries += CodeEntry.Reply(element.target, name) }
            "ListItem" -> {
                close()
                val (what, state) = splitState(name)
                val next = CodeEntry.Step(element, what, state, element.expanded, null, null, null, emptyList(), emptyList(), null)
                entries += next
                step = next
            }
            "Terminal" -> if (ofStep) update { it.copy(output = element.label?.trimEnd()) }
            "Figure" -> if (ofStep) parseChange(element.label.orEmpty())?.let { change ->
                update { it.copy(changes = it.changes + change) }
            }
            "Legend" -> if (ofStep) asked = name
            "Note" -> if (ofStep && !name.startsWith("Visual preview · step ")) {
                // An expanded step can have a reason, the exact request and extra warnings.
                update { it.copy(note = listOfNotNull(it.note, name).joinToString("\n")) }
            } else { close(); entries += CodeEntry.Note(element.target, name, false) }
            "Alert" -> { close(); entries += CodeEntry.Note(element.target, name, true) }
            "TextInput", "MultilineTextInput" -> if (ofStep) update { it.copy(reply = CodeReply(element, null, null)) }
            "Button" -> if (name != REWIND && ofStep && element.disabled != true) {
                when {
                    // The open box's own buttons, not answers; they only show with the box.
                    name == "Send" -> replySend = element
                    name == "Cancel" -> replyCancel = element
                    name == OWN_ANSWER -> own = element
                    name == SEND_ANSWERS -> sendAnswers = element
                    name == INSTEAD -> update { it.copy(instead = element) }
                    name.startsWith(ALWAYS) -> update { it.copy(answers = it.answers + CodeAnswer("Always allow", element)) }
                    asked != null -> options += CodeAnswer(name, element)
                    name == "More choices" || name == "Fewer choices" -> update { it.copy(moreChoices = element) }
                    name == "Show the exact step it asks to take" -> update { it.copy(details = CodeAnswer("Show details", element)) }
                    name == "Hide the exact step" -> update { it.copy(details = CodeAnswer("Hide details", element)) }
                    name.startsWith("Allow: ") -> update { it.copy(answers = it.answers + CodeAnswer("Allow", element)) }
                    name == "Allow all edits" || name == "Decline" -> update { it.copy(answers = it.answers + CodeAnswer(name, element)) }
                }
            }
            null -> if (ofStep && step?.let { contains(it.element, element) } == true) update { it.copy(hint = name) }
        }
    }
    close()

    val plan = inPlan.filter { it.role == "ListItem" && !it.label.isNullOrBlank() }.sortedWith(readingOrder).map {
        val (text, state) = splitState(it.named())
        PlanItem(it.target, text, state)
    }
    val working = status?.let { card ->
        CodeWorking(
            headline = card.named(),
            elapsed = inStatus.firstOrNull { it.role == "Timer" }?.named()?.takeIf { it.isNotEmpty() },
            details = inStatus.filter { it.role == null && !it.label.isNullOrBlank() }.sortedWith(readingOrder).map { it.named() }.distinct(),
        )
    }
    return CodeConversation(area, entries, plan, working)
}

private fun composer(inside: List<UiElement>, area: UiElement?): CodeComposer? {
    val box = inside.firstOrNull { it.visible && it.label == CODE_BOX_LABEL }
    // One button names how much the helper asks; pressed, it opens the choices above the box,
    // each named `<choice>: <what it means>`.
    val modeButton = inside.firstOrNull { it.visible && it.role == "Button" && it.label?.endsWith(MODE_BUTTON_SUFFIX) == true }
    val group = part(inside, "RadioGroup", MODES)
    val modes = group?.let { frame ->
        inside.filter { it.visible && it.role == "Button" && contains(frame, it) && !it.label.isNullOrBlank() }
            .sortedWith(readingOrder).map { modeChoice(it.named(), it) }
    }.orEmpty()
    // The model and how much it thinks: the button under the conversation named `<model> · <thinking>`.
    val setup = inside.filter {
        it.visible && it.role == "Button" && it !== modeButton && it.label?.contains(SEPARATOR) == true &&
            area != null && it.bounds.y >= area.bounds.y + area.bounds.height - 1 && modes.none { mode -> mode.element === it }
    }.maxByOrNull { it.bounds.y }
    val send = button(inside, "Send")
    val stop = button(inside, "Stop")
    if (box == null && send == null && stop == null) return null
    return CodeComposer(box, send, stop, button(inside, "Undo changes"), modeButton?.label?.removeSuffix(MODE_BUTTON_SUFFIX), modeButton, modes, setup)
}

private fun bar(inside: List<UiElement>): CodeBar {
    val buttons = inside.filter { it.visible && it.role == "Button" && !it.label.isNullOrBlank() }
    val project = buttons.firstNotNullOfOrNull {
        it.label!!.takeIf { name -> name.startsWith("Project ") && name.endsWith(". Copy its folder path") }
            ?.removePrefix("Project ")?.removeSuffix(". Copy its folder path")
    }
    val run = buttons.firstOrNull { it.label!!.endsWith(" this project") }
    val deploy = buttons.firstOrNull { it.label!!.startsWith("Deploy to ") }
    return CodeBar(
        project = project,
        projects = buttons.firstOrNull { it.label == PROJECTS },
        agents = buttons.firstOrNull {
            val label = it.named()
            label == "Sessions" || label.startsWith("Sessions: ") || label == "Agents" || label.startsWith("Agents: ")
        },
        newProject = buttons.firstOrNull { it.label == "New project" },
        files = buttons.firstOrNull { it.label == FILES },
        more = buttons.firstOrNull { it.label!!.startsWith("More: ") },
        run = run?.let { CodeAnswer(it.label!!.removeSuffix(" this project"), it) },
        deploy = deploy?.let { CodeAnswer(it.label!!, it) },
    )
}

private fun start(inside: List<UiElement>): CodeStart? {
    val frame = part(inside, "Group", CODE_START) ?: return null
    // The page scrolls in a small Sovra window: what is under its edge is read too, and
    // scrolled to before it is pressed.
    val members = inside.filter { within(frame, it) }
    val title = members.firstOrNull { it.role == "Heading" && it.label in START_TITLES } ?: return null
    val waiting = members.firstOrNull { it.role == "Note" && (it.label?.startsWith(WAITING_SENDS) == true || it.label?.startsWith(WAITING_DRAFT) == true) }
    val request = waiting?.label?.let { it.substring(it.indexOf('“') + 1).removeSuffix("”").trim() }?.takeIf { it.isNotEmpty() }
    val keep = members.firstOrNull { it.role == "Button" && it.label?.startsWith("Keep working on ") == true && it.disabled != true }
    // The line under the title: the first plain text below it.
    val hint = members.filter { it.role == null && !it.label.isNullOrBlank() && it.bounds.y > title.bounds.y }.minByOrNull { it.bounds.y }
    // What a box holds is not reported, so Sovra says the folder beside it.
    val place = members.firstOrNull { it.role == "Note" && it.label?.startsWith(SAVE_PLACE_PREFIX) == true }
    val here = members.firstOrNull { it.role == "Button" && it.label == START_HERE && it.disabled != true }
    val review = members.singleOrNull { it.role == "Alert" && it.label?.startsWith(CREATE_PROMPT) == true }?.let { alert ->
        val path = alert.label!!.removePrefix(CREATE_PROMPT)
        // The full path is also read aloud separately. Never approve a clipped prompt.
        if (path.isBlank() || members.none { it.role == "Note" && it.label == path }) return@let null
        val create = members.singleOrNull { it.role == "Button" && it.label == "Create the folder" } ?: return@let null
        val cancel = members.singleOrNull { it.role == "Button" && it.label == "Cancel" } ?: return@let null
        CodeFolderReview(path, request, create, cancel)
    }
    return CodeStart(
        review = review,
        frame = frame,
        hint = hint?.named(),
        request = request,
        sends = waiting?.label?.startsWith(WAITING_SENDS) == true,
        keepWorking = keep?.let { CodeAnswer(it.named(), it) },
        folder = members.firstOrNull { (it.label == CODE_FOLDER_LABEL || it.label == CODE_SAVE_FOLDER_LABEL) && it.disabled != true },
        suggested = place?.label?.removePrefix(SAVE_PLACE_PREFIX)?.trim()?.takeIf { it.isNotEmpty() },
        startHere = here?.let { CodeAnswer(it.named(), it) },
    )
}

private fun projects(list: UiElement, all: List<UiElement>): CodeProjects {
    val members = all.filter { within(list, it) }.sortedWith(readingOrder)
    val buttons = members.filter { it.role == "Button" && !it.label.isNullOrBlank() }
    val removals = buttons.filter { it.label!!.startsWith("Remove ") && it.label.endsWith(" from the list") }
    val rows = buttons.mapNotNull { row ->
        val name = row.label!!
        val archived = name.startsWith("Restore ")
        if (!archived && !name.startsWith("Resume ")) return@mapNotNull null
        val working = name.endsWith(", working")
        val title = name.substringAfter(' ').removeSuffix(", working")
        CodeProject(title, row, working, archived, row.checked == true, removals.firstOrNull { it.label == "Remove $title from the list" })
    }
    fun choice(name: String) = buttons.firstOrNull { it.visible && it.label == name }?.let { CodeChoice(name, it, it.checked == true) }
    return CodeProjects(
        list = list,
        separateProjects = members.any { it.role == "Heading" && it.label == "Projects" } ||
            buttons.any { it.label!!.startsWith("Show project ") || (it.label.startsWith("Project ") && it.label.contains(", showing")) },
        rows = rows,
        search = members.firstOrNull { it.visible && it.label in PROJECT_SEARCH_LABELS },
        recent = choice("Recent"),
        archived = choice("Archived"),
        close = buttons.firstOrNull { it.visible && it.label == "Close" },
        startNew = buttons.firstOrNull { it.visible && it.label == "Start something new" },
    )
}

private val CHANGED = Regex("""^\d+ changed by the helper$""")

private fun files(frame: UiElement, all: List<UiElement>): CodeFiles {
    val members = all.filter { within(frame, it) }.sortedWith(readingOrder)
    val buttons = members.filter { it.role == "Button" && !it.label.isNullOrBlank() }
    val entries = buttons.filter { it.label!!.startsWith("Folder ") || it.label.startsWith("Open ") }
    // Folders indent what is inside them: the distinct left edges, in order, are the depths.
    val edges = entries.map { it.bounds.x }.distinct().sorted()
    val rows = entries.map {
        val folder = it.label!!.startsWith("Folder ")
        CodeFile(it.label.substringAfter(' '), it, folder, edges.indexOf(it.bounds.x), it.checked == true)
    }
    val changed = buttons.firstOrNull { CHANGED.matches(it.label!!) }
    return CodeFiles(
        frame = frame,
        rows = rows,
        changed = changed?.let { CodeChoice(it.label!!, it, it.checked == true) },
        changes = buttons.filter { it.label!!.startsWith("See the change to ") }.map { CodeAnswer(it.label!!.removePrefix("See the change to "), it) },
        search = members.firstOrNull { it.visible && it.label == CODE_FILE_SEARCH_LABEL },
        close = buttons.firstOrNull { it.visible && it.label == "Close" },
        problem = members.firstOrNull { it.visible && it.role == "Alert" && !it.label.isNullOrBlank() }?.named(),
    )
}

private val VIEWER_SWITCHES = setOf("File", "Changes")
private val SOURCE_SWITCHES = setOf("Source", "Page", "Picture")

private fun viewer(frame: UiElement, all: List<UiElement>): CodeViewer {
    val members = all.filter { within(frame, it) }.sortedWith(readingOrder)
    val buttons = members.filter { it.visible && it.role == "Button" && !it.label.isNullOrBlank() }
    val body = buttons.firstOrNull { it.label in VIEWER_SWITCHES }
    val source = buttons.firstOrNull { it.label in SOURCE_SWITCHES }
    val document = members.firstOrNull { it.role == "Code" && !it.label.isNullOrBlank() }?.label?.let { text ->
        val more = text.endsWith(CUT_MARK)
        CodeDocument(text.substringBefore('\n'), text.substringAfter('\n', "").let { if (more) it.dropLast(1) else it }, more)
    }
    return CodeViewer(
        frame = frame,
        // A tab says whether it is the chosen one; the other buttons here do not.
        tabs = buttons.filter { it.checked != null && it !== body && it !== source }.map { CodeChoice(it.named(), it, it.checked == true) },
        closeTab = buttons.firstOrNull { it.label!!.startsWith("Close ") },
        document = document,
        change = members.firstOrNull { it.role == "Figure" }?.label?.let(::parseChange),
        drawing = members.firstOrNull { it.role == "Image" && !it.label.isNullOrBlank() }?.named(),
        switchBody = body?.let { CodeAnswer(it.named(), it) },
        switchSource = source?.let { CodeAnswer(it.named(), it) },
        back = buttons.firstOrNull { it.label == "Back to the conversation" },
    )
}

/**
 * The Code page as the computer shows it now, or null when another page is open. In a
 * narrow Sovra window only one of the projects, the files, the open file and the
 * conversation is there at a time; in a wide one several are.
 */
fun codeScreen(snapshot: InspectResult): CodeScreen? {
    val root = part(snapshot.elements, "Group", CODE_WORKSPACE) ?: return null
    val inside = snapshot.elements.filter { onPage(root, it) }
    val area = part(inside, "Log", CODE_CONVERSATION)
    val list = part(inside, "List", PROJECTS)
    val filesFrame = part(inside, "Group", FILES)
    val viewerFrame = part(inside, "Group", VIEWER)
    val overview = SESSION_PAGES.firstNotNullOfOrNull { part(inside, "Group", it) }
    val frames = listOfNotNull(area, list, filesFrame, viewerFrame, overview)
    val top = frames.minOfOrNull { it.bounds.y } ?: (root.bounds.y + root.bounds.height)
    // What Sovra says above the panes: what it is busy with, or what went wrong.
    val above = inside.filter { it.visible && it.bounds.y < top && !it.label.isNullOrBlank() }
    val starting = if (area == null) start(inside) else null
    val problem = (above + if (starting != null) inside.filter { it.visible } else emptyList()).firstOrNull {
        it.role == "Alert" && (starting?.review == null || it.label != CREATE_PROMPT + starting.review.folder)
    }
    return CodeScreen(
        root = root,
        bar = bar(inside.filter { it.bounds.y < top || frames.isEmpty() }),
        busy = above.firstOrNull { it.role == "Status" }?.named(),
        problem = problem?.named(),
        retry = if (problem != null) button(inside, "Retry") else null,
        start = starting,
        overview = overview,
        projects = list?.let { projects(it, inside) },
        conversation = area?.let { conversation(it, inside) },
        // The agents' own buttons are not the message box's.
        composer = if (overview == null) composer(inside, area) else null,
        files = filesFrame?.let { files(it, inside) },
        viewer = viewerFrame?.let { viewer(it, inside) },
        more = part(inside, "Group", MORE),
        connect = part(inside, "Group", CONNECT),
        goal = part(inside, "Group", GOAL),
        goalCard = part(inside, "Group", GOAL)?.let { codeGoal(it, inside) },
        goalChoice = (part(inside, "Group", GOAL_CHOICE) ?: part(inside, "Group", LEGACY_GOAL_CHOICE))
            ?.let { codeGoalChoice(it, inside) },
        partial = snapshot.truncated,
    )
}

/** One of the project's pickers: what it sets and what it is set to. */
/** @property caption when the value takes hold, or why it cannot change now: `Grok 4 Fast from its next step`. */
data class CodeSetting(val name: String, val value: String?, val element: UiElement, val caption: String? = null)

/** A choice made while the helper works takes hold at its next step. */
const val FROM_NEXT_STEP = " from its next step"

/** What follows the helper's name while it works: `Grok is working. You can switch when it finishes this step.` */
private const val SWITCH_WAITS_END = "when it finishes this step."

/** Sovra's line under a setting while the helper works: when a choice takes hold, or when the helper can be switched. */
fun heldNote(text: String): Boolean {
    val words = text.trim()
    return !words.contains(": ") && (words.endsWith(FROM_NEXT_STEP) || words.endsWith(SWITCH_WAITS_END))
}

/** The value a setting is set to, without what Sovra says about when it changes. The same as on iPhone. */
fun splitSetting(value: String): Pair<String, String?> {
    val text = value.trim()
    if (text.endsWith(FROM_NEXT_STEP)) {
        val shown = text.dropLast(FROM_NEXT_STEP.length).trim()
        return if (shown.isEmpty()) text to null else shown to text
    }
    val at = text.indexOf(". ")
    if (text.endsWith(SWITCH_WAITS_END) && at >= 0) {
        val shown = text.substring(0, at).trim()
        val rest = text.substring(at + 2).trim()
        return if (shown.isEmpty()) text to null else shown to rest
    }
    return text to null
}

/** Reads `How much the helper thinks: Think a little` as a setting and its choice. */
fun codeSetting(element: UiElement): CodeSetting? {
    if (element.role != "ComboBox") return null
    val label = element.label?.trim().orEmpty()
    if (label.isEmpty()) return null
    val at = label.indexOf(": ")
    if (at < 0) return CodeSetting(label, null, element)
    val (value, caption) = splitSetting(label.substring(at + 2))
    return CodeSetting(label.substring(0, at), value, element, caption)
}

/** The chat model, or the Code project's model: the name in use and the names a person can tap. */
data class ModelChoices(
    /** The model in use, in the words the computer uses for it. */
    val current: String?,
    /** Opens the list, or `Cancel change` while the list is open. */
    val opener: UiElement?,
    /** Each name is the button's whole label. Nothing is split on ": ". */
    val choices: List<CodeChoice>,
    /** Set when the computer has no other model to offer. */
    val empty: String?,
    /** The next page of names, when the list is longer than one page. */
    val more: UiElement?,
    val open: Boolean,
    /** Newer computers can search the whole catalogue, including unloaded pages. */
    val search: UiElement? = null,
    val viewport: UiElement? = null,
)

/** The chat composer's model: closed, the chip is `<name>. Change the chat model`. */
fun chatModelChoices(elements: List<UiElement>): ModelChoices? =
    modelList(elements, CHAT_MODELS) { it.label?.endsWith(CHANGE_CHAT_SUFFIX) == true }

/** The Code project's model, from the list under More. `Use the chat model` is one of the names. */
fun codeModelChoices(elements: List<UiElement>): ModelChoices? =
    modelList(elements, CODE_MODELS) { it.label == CHANGE_CODE_MODEL }

/**
 * A model list is a radio group of named buttons. A note inside it is the empty sentence.
 * The settings reader drops notes, so this looks at the group itself.
 */
private fun modelList(elements: List<UiElement>, groupName: String, closed: (UiElement) -> Boolean): ModelChoices? {
    val group = part(elements, "RadioGroup", groupName)
    if (group != null) {
        val chat = groupName == CHAT_MODELS
        val search = if (chat) part(elements, "TextInput", SEARCH_CHAT_MODELS) else null
        val viewport = if (chat) part(elements, "ScrollView", CHAT_MODEL_VIEWPORT) else null
        // The group covers all rows. Its scrolled bounds may overlap the search and Cancel
        // controls, which sit outside the viewport and must never appear as model choices.
        // Keep even a hidden row whose edge just touches the viewport.
        val buttons = elements.filter {
            it.role == "Button" && !it.label.isNullOrBlank() && contains(group, it) &&
                (if (viewport != null) !it.visible || within(viewport, it) else it.visible)
        }.sortedWith(readingOrder)
        val more = buttons.firstOrNull { it.label == SHOW_MORE_MODELS }
        val choices = buttons.filter { it.label != SHOW_MORE_MODELS }.map { CodeChoice(it.named(), it, it.checked == true) }
        val empty = elements.firstOrNull {
            it.visible && it.role == "Note" && contains(group, it) &&
                (it.label == NO_OTHER_MODELS || chat && it.label == NO_MATCHING_MODELS)
        }?.label
        val frame = viewport ?: group
        val opener = elements.filter { it.visible && it.role == "Button" && it.label == CANCEL_MODEL_CHANGE && !contains(frame, it) }
            .minByOrNull { kotlin.math.abs(it.bounds.y - frame.bounds.y) }
        val current = if (chat) elements.firstOrNull {
            it.visible && it.role == "Status" && it.label?.startsWith("Current model: ") == true
        }?.label?.removePrefix("Current model: ") else null
        return ModelChoices(current ?: choices.firstOrNull { it.chosen }?.label, opener, choices, empty, more, true, search, viewport)
    }
    val opener = elements.firstOrNull { it.visible && it.role == "Button" && closed(it) } ?: return null
    val label = opener.label.orEmpty()
    val current = if (label.endsWith(CHANGE_CHAT_SUFFIX)) label.removeSuffix(CHANGE_CHAT_SUFFIX) else null
    return ModelChoices(current, opener, emptyList(), null, null, false)
}

/**
 * What is inside one part of the Code page (its settings), as phone items. The part
 * scrolls on its own, so Sovra reports it as tall as its content: what it holds further
 * down is listed too (a press scrolls to it), and what belongs to the conversation or the
 * files that are drawn under it is left out.
 */
fun codePanel(snapshot: InspectResult, frame: UiElement, title: String): SovraPage {
    val page = pageOf(settingsElements(snapshot, frame), title, pickers = true)
    // A setting whose new choice waits for the step, or that cannot change while the helper
    // works, shows its value with what Sovra says about it underneath, said once.
    val said = page.items.filterIsInstance<PageItem.Text>().map { it.text }.toSet()
    val items = page.items.flatMap { item ->
        val setting = (item as? PageItem.Action)?.let { codeSetting(it.element) }
        val caption = setting?.caption
        if (setting == null || caption == null) listOf(item)
        else listOfNotNull(
            PageItem.Picker(setting.element, setting.name, setting.value),
            PageItem.Text("${setting.element.target}-caption", caption).takeIf { caption !in said },
        )
    }
    return page.copy(items = items)
}

/** Roles only the conversation uses. */
private val CONVERSATION_ROLES = setOf("Comment", "Article", "ListItem", "Figure", "Terminal", "Note", "Legend", "List", "Status", "Timer", "Alert", "Log")

/** Buttons the conversation has under a reply or a step. */
private fun inConversation(label: String) =
    label == "Save this answer to Saved work" || label.startsWith("Allow: ") || label == "Allow all edits" || label == "Decline" || label == "Skip" ||
        label.startsWith(ALWAYS) || label == INSTEAD || label == OWN_ANSWER || label == SEND_ANSWERS || label == REWIND

/**
 * The controls of the project's settings. The settings scroll on their own, beside the
 * conversation in a wide window and above it otherwise. Sovra reports each as tall as its
 * content, so above it, on paper, the settings
 * overlap the conversation and the message box under them, and nothing in the positions
 * says which is which. So a setting is a control inside the settings that neither the
 * conversation nor the message box has already been read as owning.
 */
internal fun settingsElements(snapshot: InspectResult, frame: UiElement): List<UiElement> {
    val screen = codeScreen(snapshot)
    val taken = buildSet {
        screen?.conversation?.entries?.filterIsInstance<CodeEntry.Step>()?.forEach { step ->
            add(step.element.target)
            step.answers.forEach { add(it.element.target) }
            step.question?.options?.forEach { add(it.element.target) }
            listOfNotNull(step.question?.skip, step.question?.own, step.question?.sendAnswers, step.instead, step.moreChoices, step.details?.element, step.reply?.box, step.reply?.send, step.reply?.cancel)
                .forEach { add(it.target) }
        }
        screen?.conversation?.entries?.filterIsInstance<CodeEntry.Request>()?.forEach { request -> request.rewind?.let { add(it.target) } }
        screen?.composer?.let { composer ->
            composer.modes.forEach { add(it.element.target) }
            listOfNotNull(composer.box, composer.send, composer.stop, composer.undo, composer.setup, composer.modeButton).forEach { add(it.target) }
        }
    }
    return snapshot.elements.filter { element ->
        // What Sovra says under a setting while the helper works is the settings' own news.
        if (element !== frame && contains(frame, element) && element.bounds.width > 0 && element.bounds.height > 0 && heldNote(element.named())) return@filter true
        element !== frame && contains(frame, element) && element.bounds.width > 0 && element.bounds.height > 0 &&
            element.kind != ElementKind.Content && element.role !in CONVERSATION_ROLES &&
            // An open picker's own search box is used through the phone's chooser, not listed;
            // and the phone's own Back closes the settings, so Sovra's button for that is not
            // offered twice.
            element.label != PICKER_SEARCH_LABEL && element.label != CLOSE_SETTINGS_LABEL &&
            !inConversation(element.label.orEmpty()) && element.target !in taken
    }
}
