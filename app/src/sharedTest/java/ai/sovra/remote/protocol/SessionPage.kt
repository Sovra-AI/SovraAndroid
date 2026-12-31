package ai.sovra.remote.protocol

/**
 * The page of an open session in the shape the computer reports it, for what the recordings in
 * `fixtures/code` do not hold: a goal and messages that wait, files that are attached, a second
 * terminal. The words are the computer's own. All of it is in sight there, one line under the other,
 * and what can be pressed has a name of its own to ask for afterwards.
 */
class SessionPage(project: String = "Bakery", session: String? = "Opening hours") {
    private val shown = mutableListOf(
        codeRoot,
        placed("projects", "Projects", "Button", 10.0, 10.0, 60.0, 30.0),
        placed("project", "Project $project. Copy its folder path", "Button", 80.0, 10.0, 120.0, 30.0),
        placed("files-btn", "Files", "Button", 210.0, 10.0, 40.0, 30.0),
        placed("review-btn", REVIEW_BAR_LABEL, "Button", 260.0, 10.0, 40.0, 30.0),
        placed("more-btn", "More: name, model, thinking, language, instructions and git", "Button", 310.0, 10.0, 40.0, 30.0),
        placed("run", "Run this project", "Button", 360.0, 10.0, 80.0, 30.0),
    )
    private var y = 100.0
    private var count = 0

    init {
        if (session != null) {
            shown += placed("heading", session, "Heading", 200.0, 56.0, 200.0, 22.0)
            shown += placed("rename", "Rename $session", "Button", 420.0, 52.0, 30.0, 30.0)
        }
        shown += placed("log", CODE_CONVERSATION, "Log", 0.0, 90.0, 1200.0, 500.0)
    }

    private fun line(label: String, role: String?, target: String = "line-${count++}", left: Double = 200.0, open: Boolean? = null) = apply {
        shown += placed(target, label, role, left, y, 1000.0 - left, 18.0).copy(expanded = open)
        y += 22
    }

    /** @param canUndo the computer offers to go back to before it, and to start a session from there. */
    fun asked(text: String, canUndo: Boolean = false) = apply {
        if (canUndo) {
            shown += placed("fork", FORK_LABEL, "Button", 130.0, y, 24.0, 18.0)
            shown += placed("rewind", "Go back to before this request", "Button", 160.0, y, 24.0, 18.0)
        }
        line(text, "Comment")
    }

    fun replied(text: String) = line(text, "Article")

    /** @param open whether its change or output shows. Null when there is nothing to open. */
    fun step(what: String, state: String, target: String = "line-${count++}", open: Boolean? = null, hint: String? = null) = apply {
        if (hint != null) shown += placed("line-${count++}", hint, null, 900.0, y + 1, 60.0, 16.0)
        line("$what · $state", "ListItem", target, left = 220.0, open = open)
    }

    /** Something that stands under the step before: a `Note`, a `Figure` or the `Terminal` of its output. */
    fun under(label: String, role: String) = line(label, role, left = 230.0)

    fun note(label: String, role: String = "Note") = line(label, role)

    fun plan(vararg items: String) = apply {
        shown += placed("plan", "Plan", "List", 200.0, y, 800.0, 20.0 + items.size * 22)
        y += 20
        items.forEach { line(it, "ListItem", left = 220.0) }
    }

    fun works(headline: String, elapsed: String, vararg details: String) = apply {
        shown += placed("works", headline, "Status", 200.0, y, 800.0, 24.0 + details.size * 22)
        shown += placed("elapsed", elapsed, "Timer", 940.0, y + 2, 40.0, 18.0)
        y += 24
        details.forEach { line(it, null, left = 220.0) }
    }

    /** @param status `Goal active: …`, `Goal paused: …` or `Goal met: …`, and [buttons] what its state allows, by their name there. */
    fun goal(status: String, vararg buttons: String) = apply {
        shown += placed("goal", "Goal", "Group", 200.0, 596.0, 800.0, 30.0)
        shown += placed("goal-details", status + GOAL_DETAILS_SUFFIX, "Button", 204.0, 600.0, 22.0, 22.0)
        shown += placed("goal-status", status, "Status", 230.0, 600.0, 300.0, 20.0)
        buttons.forEachIndexed { at, label -> shown += placed(label, label, "Button", 700.0 + at * 100, 600.0, 90.0, 22.0) }
    }

    /** Messages that wait above the box, each `<when it goes in><its words>`. Only the next step takes one without a **Send now**. */
    fun waiting(vararg messages: String) = apply {
        messages.forEachIndexed { at, label ->
            val top = 630.0 + at * 22
            val words = checkNotNull(parseQueuedMessageLabel(label)).second
            shown += placed("waits-$at", label, "Status", 200.0, top, 800.0, 20.0)
            if (!label.startsWith(QUEUED_NEXT_STEP_PREFIX)) shown += placed("send-$at", "Send now", "Button", 860.0, top + 1, 60.0, 18.0)
            shown += placed("remove-$at", "Remove “$words”", "Button", 960.0, top + 1, 28.0, 18.0)
        }
    }

    /** The message box, with what is [attached] and what can be put back. */
    fun box(works: Boolean = false, mode: String = "Ask first", redo: Boolean = false, attached: List<String> = emptyList()) = apply {
        shown += placed("box", CODE_BOX_LABEL, "MultilineTextInput", 200.0, 716.0, 800.0, 30.0)
        shown += placed("attach", ATTACH_LABEL, "Button", 200.0, 750.0, 30.0, 30.0)
        shown += placed("mode", "$mode. Choose how much the helper asks before it acts", "Button", 240.0, 750.0, 120.0, 30.0)
        if (redo) shown += placed("redo", REDO_LABEL, "Button", 780.0, 750.0, 80.0, 30.0)
        if (attached.isNotEmpty()) shown += placed("attached", ATTACHED_GROUP, "Group", 200.0, 696.0, 800.0, 18.0)
        attached.forEachIndexed { at, name -> shown += placed("attached-$at", "Remove $name", "Button", 210.0 + at * 120, 697.0, 100.0, 16.0) }
        shown += if (works) placed("stop", "Stop", "Button", 960.0, 750.0, 40.0, 30.0) else placed("send", "Send", "Button", 960.0, 750.0, 40.0, 30.0)
    }

    /** Two terminals under the conversation, the first of them showing. */
    fun terminal(output: String?, earlier: Boolean = false) = apply {
        shown += placed("terminal", TERMINAL_GROUP, "Group", 0.0, 400.0, 1200.0, 190.0)
        shown += placed("terminals", TERMINALS_GROUP, "Group", 10.0, 405.0, 300.0, 30.0)
        shown += placed("terminal-1", "Terminal 1, showing", "Button", 14.0, 407.0, 100.0, 26.0).copy(checked = true)
        shown += placed("terminal-2", "Show terminal 2", "Button", 120.0, 407.0, 100.0, 26.0)
        shown += placed("terminal-new", OPEN_ANOTHER_TERMINAL, "Button", 320.0, 407.0, 30.0, 26.0)
        if (earlier) {
            shown += placed("earlier", EARLIER_OUTPUT_STATUS, "Status", 500.0, 407.0, 300.0, 26.0)
            shown += placed("newest", BACK_TO_NEWEST, "Button", 820.0, 407.0, 120.0, 26.0)
        }
        if (output != null) shown += placed("output", output, "Terminal", 10.0, 440.0, 1180.0, 140.0)
    }

    /** The conversation makes room for what stands beside it. */
    private fun narrow(width: Double) = shown.replaceAll { if (it.target == "log") it.copy(bounds = it.bounds.copy(width = width)) else it }

    private var inMore = 80.0

    /** The settings that **More** opens beside the conversation: [lines] from the top, each with its role. What can be pressed is called there as it is here. */
    fun more(vararg lines: Pair<String, String?>) = apply {
        if (inMore == 80.0) {
            narrow(780.0)
            shown += placed("more", "More for this project", "Group", 800.0, 50.0, 400.0, 640.0)
        }
        lines.forEach { (label, role) ->
            shown += placed(label, label, role, 830.0, inMore, 350.0, 20.0)
            inMore += 26
        }
    }

    /** A part of those settings with a frame of its own, such as the goal or the services. */
    fun group(name: String, vararg lines: Pair<String, String?>) = apply {
        shown += placed(name, name, "Group", 820.0, inMore, 370.0, lines.size * 26.0)
        more(*lines)
    }

    /**
     * The files that are open, beside the conversation: the first of [tabs] shows, and [body] is what is seen of it, in its role there.
     *
     * @param switches the buttons over it that lead to another look at the same file.
     */
    fun viewer(tabs: List<String>, body: String, role: String, vararg switches: String) = apply {
        narrow(480.0)
        shown += placed("viewer", "File viewer", "Group", 500.0, 50.0, 700.0, 640.0)
        tabs.forEachIndexed { at, name -> shown += placed(name, name, "Button", 510.0 + at * 100, 54.0, 90.0, 30.0).copy(checked = at == 0) }
        switches.forEachIndexed { at, name -> shown += placed(name, name, "Button", 900.0 + at * 100, 54.0, 90.0, 30.0) }
        shown += placed("body", body, role, 500.0, 90.0, 700.0, 600.0)
    }

    fun add(vararg elements: UiElement) = apply { shown += elements }

    fun view(open: String? = "bakery") = InspectResult(shown.toList(), shown.size, false, "dark", 100, "r1", codeSession = open)
}
