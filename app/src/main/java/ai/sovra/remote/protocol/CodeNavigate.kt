/*
 * Works Sovra's Code page on the computer the way a person would: opens it, brings the
 * part that is wanted to the front, scrolls a control into the window before pressing it,
 * and sends a request through the real message box. Every step is a real,
 * revision-guarded press or keystroke; a failed step stops the flow and nothing is replayed.
 */
package ai.sovra.remote.protocol

import kotlin.math.ceil
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

/** How many times a flow looks again while the page settles or scrolls. */
private const val MAX_STEPS = 12

/** Roughly how far one scrolled line moves Sovra's page, in its own units. */
private const val LINE = 20.0

private inline fun <T> Outcome<T>.orStop(block: (Outcome.Failed) -> Nothing): T = when (this) {
    is Outcome.Ok -> value
    is Outcome.Failed -> block(this)
}

private fun gone() = fail(ErrorCode.StaleObservation, "That is no longer on your computer's screen. Look again.")

/** Show Code on the computer if another page is open. */
suspend fun openCodePage(client: RemoteClient): Outcome<InspectResult> {
    val view = client.inspect().orStop { return it }
    if (showsCode(view)) return ok(view)
    val nav = findNavigation(view, "Code") ?: return fail(ErrorCode.InvalidRequest, "Code is not reachable from this screen on your computer.")
    client.act(Intent.Click(nav.ref())).orStop { return it }
    return client.inspect()
}

/** Which scrolling part of Code a control sits in, so it can be scrolled into the window. */
private fun frameOf(view: InspectResult, screen: CodeScreen, element: UiElement): UiElement? {
    // Sovra reports the project's settings as tall as their content. What shows of them ends
    // where the conversation begins when it is under them, and with the page when it is beside.
    val more = screen.more
    if (more != null && settingsElements(view, more).any { it.target == element.target }) {
        val under = screen.conversation?.area?.bounds?.takeIf { it.y > more.bounds.y && it.x < more.bounds.x + more.bounds.width && more.bounds.x < it.x + it.width }
        val floor = under?.y ?: (screen.root.bounds.y + screen.root.bounds.height)
        return more.copy(bounds = more.bounds.copy(height = (floor - more.bounds.y).coerceAtLeast(1.0)))
    }
    return listOfNotNull(
        screen.conversation?.area,
        screen.files?.frame,
        screen.projects?.list,
        screen.viewer?.frame,
        screen.start?.frame,
        screen.review?.frame,
        screen.gitMap?.frame,
        screen.terminal?.frame,
        screen.liveOutput?.frame,
    ).firstOrNull { within(it, element) }
}

/** How many lines to scroll `frame` so `element` is wholly inside it; 0 when it already is. */
internal fun linesToReveal(frame: UiElement, element: UiElement): Int {
    val f = frame.bounds
    val b = element.bounds
    val below = b.y + b.height - (f.y + f.height)
    val above = f.y - b.y
    // Bounded before it becomes a whole number: a computer could report anything.
    fun lines(distance: Double) = ceil(distance / LINE).coerceIn(0.0, 99.0).toInt() + 1
    return when {
        // Negative lines move down the page.
        above > 0.5 -> lines(above)
        // Taller than the frame: with its top inside, no more of it can be shown.
        below > 0.5 && b.height < f.height -> -lines(below)
        below > 0.5 && !element.visible -> -lines(b.y - f.y)
        else -> 0
    }
}

/**
 * Press a control on the Code page. Sovra presses the middle of what shows of a control,
 * so one that has scrolled partly out of its frame is brought wholly into it first:
 * otherwise the press could land on whatever is drawn over the rest of it.
 */
suspend fun pressInCode(client: RemoteClient, element: ElementRef, review: CodeReview? = null): Outcome<Unit> {
    repeat(MAX_STEPS) {
        val view = client.inspect().orStop { return it }
        val target = resolveElement(element, view) ?: return gone()
        if (target.disabled == true) return fail(ErrorCode.InvalidRequest, "That is not available on your computer right now.")
        val frame = codeScreen(view)?.let { frameOf(view, it, target) }
            ?: chatModelChoices(view.elements)?.takeIf { models ->
                models.more == target || models.choices.any { it.element == target }
            }?.viewport
        val lines = frame?.let { linesToReveal(it, target) } ?: 0
        if (lines == 0) {
            if (!target.visible) return fail(ErrorCode.InvalidRequest, "That is hidden on your computer right now.")
            if (review != null && target.label != element.label) return gone()
            client.act(Intent.Click(target.ref(), review)).orStop { return it }
            return ok(Unit)
        }
        client.act(Intent.Scroll(frame!!.ref(), lines)).orStop { return it }
    }
    return fail(ErrorCode.InvalidRequest, "Could not bring that into view on your computer.")
}

/** How often it is looked at what a press did there, and how long between two looks. */
private const val LOOKS = 10
private const val LOOK_MS = 120L

/** The same for a session that was opened, until the computer names it. */
private const val OPEN_LOOKS = 40
private const val OPEN_LOOK_MS = 500L

/** From a page of its own it takes four presses at most, one more for a list that was in the way first or that stays open. */
private const val MAX_PRESSES = 6

/** The list, the files, a file or the pins, and the running page can cover the conversation, all over each other. */
private const val MAX_COVERS = 4

const val NOT_BACK = "The conversation did not come back on your computer. Open a session there."
const val PLACE_FIRST = "Choose where your new project goes first."

/**
 * Bring the conversation (or the Start page) back when the projects, the files, an open file, the
 * pins of a board or the running page have taken its place, or when the computer shows its Git
 * page, every session, New session or a terminal there. A projects list that only stands beside it
 * is left alone.
 *
 * Every press is decided by a look at the computer and counts only for the page that was seen, also
 * after a lost answer. It ends on the Start page when no session is open there or something waits on
 * it, and on the sessions when the open one is of another project. When it does not come, that is said.
 */
suspend fun showCodeConversation(
    client: RemoteClient,
    /** What covers the page closes, and no page is turned: whichever is under it stays. */
    stays: Boolean = false,
    back: CodeWayBack = CodeWayBack(),
    /** What is as good as the conversation, and stays. */
    there: (CodeScreen) -> Boolean = { false },
): Outcome<InspectResult> {
    var view = openCodePage(client).orStop { return it }
    var presses = 0
    var covers = 0
    var waits = 0
    val began = TimeSource.Monotonic.markNow()
    while (true) {
        val screen = codeScreen(view)
        val page = codePage(view)
        if (screen == null || page == null) return fail(ErrorCode.InvalidRequest, "Code is not showing on your computer.")
        if (there(screen) || (stays && screen.elsewhere)) return ok(view)
        // Only its list of projects still stands beside the conversation then.
        val end = { if (screen.conversation != null) ok(view) else fail(ErrorCode.InvalidRequest, NOT_BACK) }
        val press = when (val way = back.next(screen, view.codeSession)) {
            CodeWay.Here -> return if (back.placeFirst) fail(ErrorCode.InvalidRequest, PLACE_FIRST) else ok(view)
            CodeWay.None -> return if (back.elsewhere) end() else ok(view)
            CodeWay.Wait -> {
                if (++waits > OPEN_LOOKS || began.elapsedNow().inWholeMilliseconds > CODE_ASK_MS) return fail(ErrorCode.InvalidRequest, NOT_BACK)
                delay(OPEN_LOOK_MS)
                view = client.inspect().orStop { return it }
                continue
            }
            is CodeWay.Press -> way
        }
        if (if (press.uncovers) ++covers > MAX_COVERS else ++presses > MAX_PRESSES) return end()
        back.pressing(press.button, screen, view.codeSession)
        val answer = client.act(Intent.Click(press.button.ref(), page))
        val failed = (answer as? Outcome.Failed)?.code
        if (failed == ErrorCode.StaleObservation) {
            // Not pressed: somebody turned the page meanwhile.
            back.notPressed()
            view = client.inspect().orStop { return it }
            continue
        }
        // Without an answer it may have been pressed.
        if (answer is Outcome.Failed && failed != ErrorCode.OutcomeUnknown) return answer
        view = whenTurned(client, page).orStop { return it }
        // It answered and shows the same: another press would do no more.
        if (codePage(view) == page && failed == null) return end()
    }
}

/** The computer's window as soon as it is on another page than [before], or as it is after a while. */
private suspend fun whenTurned(client: RemoteClient, before: CodePage): Outcome<InspectResult> {
    var view = client.inspect().orStop { return it }
    repeat(LOOKS - 1) {
        if (codePage(view) != before) return ok(view)
        delay(LOOK_MS)
        view = client.inspect().orStop { return it }
    }
    return ok(view)
}

/**
 * Code with the open session in front, when Git, the sessions, a terminal or a Start page that nobody asked for had the page there.
 *
 * @param uncovered the part shows only where the conversation does, and so what covers that closes first.
 */
private suspend fun codeSessionPage(client: RemoteClient, back: CodeWayBack, uncovered: Boolean): Outcome<InspectResult> {
    val view = openCodePage(client).orStop { return it }
    val screen = codeScreen(view) ?: return ok(view)
    // In a small window the list of projects covers such a page, and then the bar names no project either.
    val away = screen.elsewhere || screen.start != null || (screen.covered && (uncovered || (screen.listCovers && screen.bar.project == null)))
    return if (away || back.opens) showCodeConversation(client, back = back) else ok(view)
}

/**
 * Press [button] in the page of the open session, and look until [shows] is there or it is clear that it does not come.
 * What was asked for must be known when the person leaves it again: it is closed then.
 */
private suspend fun openInCode(client: RemoteClient, button: UiElement, shows: (CodeScreen) -> Any?): Outcome<InspectResult> {
    client.act(Intent.Click(button.ref())).orStop { return it }
    var view = client.inspect().orStop { return it }
    repeat(LOOKS - 1) {
        if (codeScreen(view)?.let(shows) != null) return ok(view)
        delay(LOOK_MS)
        view = client.inspect().orStop { return it }
    }
    return ok(view)
}

/**
 * Show the Start page. `Start something new` leaves it again when it is pressed there, and would
 * drop what waits on it into the session that was open before. So a list that covers the page in a
 * small window closes first, to see what is under it.
 */
suspend fun showCodeStart(client: RemoteClient): Outcome<InspectResult> {
    // When the list does not close, it is not known what is under it, and nothing is pressed over it.
    suspend fun look() = showCodeConversation(client, stays = true).let { if (it is Outcome.Failed && it.message == NOT_BACK) fail(it.code, NO_START) else it }
    var view = look().orStop { return it }
    repeat(MAX_PRESSES) {
        val screen = codeScreen(view)
        val page = codePage(view)
        if (screen == null || page == null) return fail(ErrorCode.InvalidRequest, "Code is not showing on your computer.")
        if (screen.start != null) return ok(view)
        // A project is open: its Start page is behind New.
        val way = screen.bar.newProject ?: screen.projects?.startNew ?: screen.bar.projects
            ?: return fail(ErrorCode.InvalidRequest, "The Start page is not reachable on your computer.")
        val answer = client.act(Intent.Click(way.ref(), page))
        if (answer is Outcome.Failed && answer.code == ErrorCode.StaleObservation) {
            // Not pressed: somebody turned the page meanwhile, and a list can cover another one now.
            view = look().orStop { return it }
            return@repeat
        }
        if (answer is Outcome.Failed && answer.code != ErrorCode.OutcomeUnknown) return answer
        view = whenTurned(client, page).orStop { return it }
        if (codePage(view) == page) return fail(ErrorCode.InvalidRequest, NO_START)
    }
    return if (codeScreen(view)?.start != null) ok(view) else fail(ErrorCode.InvalidRequest, NO_START)
}

private const val NO_START = "The Start page did not open on your computer."

/** Show the list of projects. */
suspend fun showCodeProjects(client: RemoteClient): Outcome<InspectResult> {
    val view = openCodePage(client).orStop { return it }
    val screen = codeScreen(view) ?: return fail(ErrorCode.InvalidRequest, "Code is not showing on your computer.")
    if (screen.projects != null) return ok(view)
    val button = screen.bar.projects ?: return fail(ErrorCode.InvalidRequest, "Your projects are not reachable from this screen on your computer.")
    client.act(Intent.Click(button.ref())).orStop { return it }
    return client.inspect()
}

/** What a press on the way to the files can change. */
private fun whatShows(screen: CodeScreen) = listOf(screen.files != null, screen.viewer != null, screen.projects != null, screen.bar.files?.checked == true)

/** Show the open project's files. */
suspend fun showCodeFiles(client: RemoteClient, back: CodeWayBack = CodeWayBack()): Outcome<InspectResult> {
    var view = codeSessionPage(client, back, uncovered = false).orStop { return it }
    if (back.astray) return ok(view)
    repeat(4) {
        val screen = codeScreen(view) ?: return fail(ErrorCode.InvalidRequest, "Code is not showing on your computer.")
        if (screen.files != null) return ok(view)
        // A projects list beside the conversation is not in the way.
        val way = screen.bar.files?.takeIf { screen.conversation != null && it.checked != true }
            // In a narrow window the projects list or an open file covers the files.
            ?: screen.projects?.close ?: screen.projects?.let { screen.bar.projects } ?: screen.bar.files
            ?: return fail(ErrorCode.InvalidRequest, "Open a project on your computer first.")
        // The same button closes them, so it is not pressed again before something has changed there.
        val before = whatShows(screen)
        view = openInCode(client, way) { now -> now.takeIf { whatShows(it) != before } }.orStop { return it }
    }
    return if (codeScreen(view)?.files != null) ok(view) else fail(ErrorCode.InvalidRequest, "The files did not open on your computer.")
}

/** Replace the text of a box on the computer (empty clears it). */
internal suspend fun fill(client: RemoteClient, box: UiElement, text: String, modelSearch: ElementRef? = null): Outcome<Unit> {
    // "secondary" is Cmd on macOS and Ctrl elsewhere (GPUI keystroke syntax).
    for (step in listOf(Intent.Click(box.ref()), Intent.Key("secondary-a"), Intent.Key("backspace"))) {
        client.act(step, modelSearch = modelSearch).orStop { return it }
    }
    for (step in planTyping(text.replace("\u0000", ""))) client.act(step, modelSearch = modelSearch).orStop { return it }
    return ok(Unit)
}

/** Replace the chat model filter without pressing Enter or selecting a result. */
suspend fun searchChatModels(client: RemoteClient, query: String): Outcome<Unit> {
    val view = client.inspect().orStop { return it }
    val search = chatModelChoices(view.elements)?.search ?: return gone()
    return fill(client, search, query.replace('\n', ' ').replace('\r', ' ').trim(), modelSearch = search.ref())
}

/**
 * Answer a waiting card in your own words: press `open` (Type your own answer, or Tell it
 * what to do instead), which opens a box under the card on the computer, type `text` into
 * it and send it with the box's own Send (Enter when Sovra shows none).
 *
 * @param review the step the words were written for. When another one waits there now, or this one
 * asks something else, nothing is typed.
 */
suspend fun replyInCode(client: RemoteClient, open: ElementRef, text: String, review: CodeEntry.Step? = null, session: String? = null): Outcome<Unit> {
    val words = text.replace("\u0000", "").trim()
    if (words.isEmpty()) return fail(ErrorCode.InvalidRequest, "Write your answer first.")
    pressInCode(client, open, review).orStop { return it }
    suspend fun reply(): Outcome<CodeReply?> {
        val view = client.inspect().orStop { return it }
        val now = codeScreen(view)?.conversation?.waiting
        if ((session != null && view.codeSession != session) || (review != null && now?.asksTheSame(review) != true)) return gone()
        return ok(now?.reply)
    }
    var opened: CodeReply? = null
    for (look in 0 until 5) {
        opened = reply().orStop { return it }
        if (opened != null) break
    }
    val box = opened?.box ?: return fail(ErrorCode.InvalidRequest, "The answer box did not open on your computer.")
    pressInCode(client, box.ref()).orStop { return it }
    val shown = reply().orStop { return it } ?: return gone()
    fill(client, shown.box, words).orStop { return it }
    val send = reply().orStop { return it }?.send
    if (send != null) return pressInCode(client, send.ref())
    client.act(Intent.Key("enter")).orStop { return it }
    return ok(Unit)
}

/** Replace what is in one of Code's boxes (a search box): empty shows everything again. */
suspend fun fillCodeBox(client: RemoteClient, box: ElementRef, text: String): Outcome<Unit> {
    val view = client.inspect().orStop { return it }
    val target = resolveElement(box, view) ?: return gone()
    return fill(client, target, text)
}

/**
 * Choose a project on the computer by its name; one the list has not drawn is found with the list's search.
 * A current computer shows the project's sessions then, and still calls the session open that was
 * open before. That one belongs to another project, so it is not brought back.
 *
 * @param target the button that was seen, where two can have one name.
 */
suspend fun openCodeProject(client: RemoteClient, title: String, target: String? = null): Outcome<Unit> {
    var searched = false
    repeat(MAX_STEPS) {
        val view = showCodeProjects(client).orStop { return it }
        val projects = codeScreen(view)?.projects ?: return fail(ErrorCode.InvalidRequest, "Your projects are not showing on your computer.")
        val named = projects.projectEntries.filter { it.name == title }.map { it.element } + projects.rows.filter { it.title == title }.map { it.element }
        val rows = named.filter { target == null || it.target == target }
        if (rows.size > 1) return fail(ErrorCode.InvalidRequest, "Several sessions have that name. Choose one from Sessions.")
        if (rows.size == 1) {
            pressInCode(client, rows.single().ref()).orStop { return it }
            // What still shows for a moment is the project before.
            val turned = codePage(view)?.let { whenTurned(client, it) }
            // Show every project again next time; the one chosen stays open.
            if (searched) (turned as? Outcome.Ok)?.value?.let(::codeScreen)?.projects?.search?.let { fill(client, it, "") }
            showCodeConversation(client, stays = true).orStop { return it }
            return ok(Unit)
        }
        if (target != null) return gone()
        if (searched) return fail(ErrorCode.InvalidRequest, "Could not find that project on your computer. It may have been removed.")
        val box = projects.search ?: return fail(ErrorCode.InvalidRequest, "Could not find that project on your computer.")
        fill(client, box, title).orStop { return it }
        searched = true
    }
    return fail(ErrorCode.InvalidRequest, "Could not find that project on your computer.")
}

/**
 * Open the folder at `path` as a project. A missing folder can prompt for confirmation.
 * A request waiting on the Start page goes to it. When the folder box already holds
 * `path` (the folder Sovra suggested), Sovra's own "Start here" is pressed; otherwise
 * the folder is typed over what the box holds. Never Sovra's "Choose a folder…": it
 * opens a window on the computer that a phone cannot see.
 */
suspend fun openCodeFolder(client: RemoteClient, path: String): Outcome<Unit> {
    val folder = path.replace("\u0000", "").trim()
    if (folder.isEmpty()) return fail(ErrorCode.InvalidRequest, "Write where the folder is first.")
    val start = codeScreen(showCodeStart(client).orStop { return it })?.start
    val here = start?.startHere
    if (here != null && start.suggested == folder) return pressOnStart(client, here.element.ref())
    val box = start?.folder ?: return fail(ErrorCode.InvalidRequest, NO_START)
    // In a small Sovra window the box can be under the page's edge: bring it in
    // (this presses it, which is where the typing goes anyway).
    pressInCode(client, box.ref()).orStop { return it }
    val shown = (client.inspect().orStop { return it }).let(::codeScreen)?.start?.folder ?: return gone()
    fill(client, shown, folder).orStop { return it }
    client.act(Intent.Key("enter")).orStop { return it }
    return sessionInFront(client)
}

/** Press [button] of the Start page, which goes to a session: `Keep working on`, `Start here` or `Create the folder`. */
suspend fun pressOnStart(client: RemoteClient, button: ElementRef, review: CodeReview? = null): Outcome<Unit> {
    pressInCode(client, button, review).orStop { return it }
    return sessionInFront(client)
}

/**
 * What waited goes to the helper there when its message box shows. The files, a file or the running
 * page can still cover that, and then they close. It was pressed already: nothing here is a failure.
 */
private suspend fun sessionInFront(client: RemoteClient): Outcome<Unit> {
    repeat(LOOKS) { look ->
        if (look > 0) delay(LOOK_MS)
        val screen = (client.inspect() as? Outcome.Ok)?.value?.let(::codeScreen) ?: return ok(Unit)
        if (screen.start == null) {
            if (screen.covered && !screen.elsewhere) showCodeConversation(client)
            return ok(Unit)
        }
        // It asks first whether the folder is to be made.
        if (screen.start.review != null && look > 0) return ok(Unit)
    }
    return ok(Unit)
}

/**
 * Send a request through Code's real message box. Uses the atomic 1-round-trip
 * `send_code` action first, and falls back transparently to the multi-step typing flow
 * (held under User priority so background polls cannot interleave) on older computers.
 * `partial` on failure says some text may already be in the box on the computer.
 *
 * @return what the computer says of a request that it took, or null when there is nothing to say.
 */
suspend fun sendCodeRequest(client: RemoteClient, text: String, session: String? = null): Pair<Outcome<String?>, Boolean> {
    val message = text.replace("\u0000", "")
    if (message.isBlank()) return fail(ErrorCode.InvalidRequest, "Write what you want first.") to false
    if (client.supportsAtomicSend != false) {
        when (val atomic = client.sendCode(message, session)) {
            is Outcome.Ok -> {
                val notice = atomic.value.notice
                return if (notice != null) fail(ErrorCode.InvalidRequest, explainNotice(notice)) to true
                else ok(atomic.value.told) to false
            }
            is Outcome.Failed -> {
                if (atomic.code != ErrorCode.InvalidRequest || client.supportsAtomicSend != false) {
                    return atomic to (atomic.code == ErrorCode.OutcomeUnknown)
                }
            }
        }
    }
    return client.withUserPriority { sendCodeRequestLegacy(client, message, session) }
}

private suspend fun sendCodeRequestLegacy(client: RemoteClient, message: String, session: String?): Pair<Outcome<String?>, Boolean> {
    val page = showCodeConversation(client)
    if (page is Outcome.Failed) return page to false
    val view = (page as Outcome.Ok).value
    if (session != null && view.codeSession != null && view.codeSession != session) {
        return fail(ErrorCode.InvalidRequest, "The coding session changed. Reopen the original session before sending.") to false
    }
    val box = codeScreen(view)?.composer?.box
        ?: return fail(ErrorCode.InvalidRequest, "Open a project first: there is no message box on your computer yet.") to false
    // The phone's text is the whole request: clear anything left in the box there first.
    for (step in listOf(Intent.Click(box.ref()), Intent.Key("secondary-a"), Intent.Key("backspace"))) {
        val result = client.act(step)
        if (result is Outcome.Failed) return result to false
    }
    var typedAny = false
    for (step in planTyping(bareCommand(message))) {
        val result = client.act(step)
        if (result is Outcome.Failed) return result to (typedAny || result.code == ErrorCode.OutcomeUnknown)
        typedAny = true
    }
    val sent = client.act(Intent.Key("enter"))
    if (sent is Outcome.Failed) {
        return fail(sent.code, "Your text is in the message box on your computer but may not be sent: ${sent.message}") to true
    }
    return ok(null) to false
}

/** Only offer names people can tell apart, even though the request uses the helper’s id. */
fun AgentBoard.codeHelpers(): List<AgentHelper> = helpers.filter { helper ->
    helper.name.isNotBlank() && helper.name.none(Char::isISOControl) &&
        helpers.count { it.name.trim().equals(helper.name.trim(), ignoreCase = true) } == 1
}

/** A helper can sign out, or the computer can switch agents while the choice is open. */
suspend fun chooseCodeHelper(client: RemoteClient, picker: ElementRef, helper: AgentHelper, session: String?): Outcome<Unit> {
    if (session.isNullOrBlank()) return fail(ErrorCode.InvalidRequest, "Choose the helper on your computer, or update Sovra there.")
    val board = client.agents().orStop { return it }
    if (board.loading || helper !in board.codeHelpers()) {
        return fail(ErrorCode.InvalidRequest, "That helper is no longer available. Check the list again.")
    }
    val view = client.inspect().orStop { return it }
    val row = view.elements.singleOrNull { it.ref() == picker } ?: return gone()
    if (view.codeSession != session || !showsCode(view) || !row.visible || row.disabled == true || codeSetting(row)?.name != ROW_WHO) return gone()
    // Input focus on the computer can move after the last inspection. Never type the name or press Enter.
    val result = client.agent(AgentRequest.SetHelper(session, helper.id ?: "sovra"))
    if (result is Outcome.Failed) {
        if (result.code == ErrorCode.InvalidRequest) {
            return fail(result.code, "Check this session and helper on your computer. If needed, update Sovra there to switch helpers.")
        }
        return result
    }
    return ok(Unit)
}

/** The search box Sovra shows inside a picker that is open. */
const val PICKER_SEARCH_LABEL = "Search..."

internal const val NO_SUCH_CHOICE = "Your computer has no choice with that name. Check the spelling, or choose it on your computer."

/**
 * Types [text] into the [search] box of an open list and presses Enter. That takes the first name with those words
 * in it, and the list closes. Without such a name Enter does nothing and the list stays open, which is how the
 * phone knows. The computer can need a moment to close it.
 *
 * @return whether it was taken.
 */
internal suspend fun takesTyped(client: RemoteClient, search: UiElement, text: String): Outcome<Boolean> {
    fill(client, search, text).orStop { return it }
    client.act(Intent.Key("enter")).orStop { return it }
    repeat(LOOKS) { look ->
        if (look > 0) delay(LOOK_MS)
        val view = client.inspect().orStop { return it }
        if (view.elements.none { it.visible && it.label == PICKER_SEARCH_LABEL }) return ok(true)
    }
    return ok(false)
}

/**
 * Choose from a picker that does not list its choices (language, how much the helper
 * thinks, or which board). Sovra reports that picker's search box
 * but not its choices, so the choice is typed there ([takesTyped]). A list that does not have it is
 * closed, so that nothing is left in it.
 * The chat model and the Code project's model are named buttons: [chooseModel].
 */
suspend fun chooseInCode(client: RemoteClient, picker: ElementRef, choice: String, session: String? = null): Outcome<Unit> {
    val text = choice.replace("\u0000", "").trim()
    if (text.isEmpty()) return fail(ErrorCode.InvalidRequest, "Write the choice first.")
    var view = client.inspect().orStop { return it }
    val target = resolveElement(picker, view) ?: return gone()
    if (target.label != picker.label || target.disabled == true || (session != null && session != view.codeSession)) return gone()
    if (target.expanded != true) {
        pressInCode(client, target.ref()).orStop { return it }
        view = client.inspect().orStop { return it }
    }
    if (session != null && session != view.codeSession) return gone()
    val search = view.elements.firstOrNull { it.visible && it.label == PICKER_SEARCH_LABEL }
        ?: return fail(ErrorCode.InvalidRequest, "The list of choices did not open on your computer.")
    if (takesTyped(client, search, text).orStop { return it }) return ok(Unit)
    // Without another look first: the less time between the last one and this, the less a list can close in it.
    client.act(Intent.Key("escape")).orStop { return it }
    return fail(ErrorCode.InvalidRequest, NO_SUCH_CHOICE)
}

/** Which model list `listName` is. The chat list is the one that is not the Code list. */
private fun listedModels(elements: List<UiElement>, listName: String): ModelChoices? =
    if (listName == CODE_MODELS) codeModelChoices(elements) else chatModelChoices(elements)

/**
 * Set the chat model, or the Code project's model, by pressing the name the computer
 * shows. Never types into a search box: if the name is not on this page, the next page
 * is opened, and if it is still missing the choice is refused.
 */
suspend fun chooseModel(client: RemoteClient, listName: String, choice: String): Outcome<Unit> {
    val name = choice.replace("\u0000", "").trim()
    if (name.isEmpty()) return fail(ErrorCode.InvalidRequest, "Choose a model first.")
    repeat(MAX_STEPS) {
        val view = client.inspect().orStop { return it }
        val models = listedModels(view.elements, listName)
            ?: return fail(ErrorCode.InvalidRequest, "Changing the model is not available on your computer right now.")
        val match = models.choices.firstOrNull { it.label == name }
        if (match != null) return pressInCode(client, match.element.ref())
        if (models.open) {
            val more = models.more
            if (more != null) {
                pressInCode(client, more.ref()).orStop { return it }
                return@repeat
            }
            return fail(ErrorCode.InvalidRequest, "That model is not in the list on your computer.")
        }
        val opener = models.opener
            ?: return fail(ErrorCode.InvalidRequest, "Changing the model is not available on your computer right now.")
        pressInCode(client, opener.ref()).orStop { return it }
    }
    return fail(ErrorCode.InvalidRequest, "That model is not in the list on your computer.")
}

/** Leave the model as it is. Does nothing when the list is already closed, and never picks a model. */
suspend fun cancelModelChange(client: RemoteClient, listName: String): Outcome<Unit> {
    val view = client.inspect().orStop { return it }
    val models = listedModels(view.elements, listName)
    val opener = models?.opener
    if (models?.open != true || opener == null || opener.label != CANCEL_MODEL_CHANGE) return ok(Unit)
    return pressInCode(client, opener.ref())
}

/** Close a picker that was opened and not used. */
suspend fun closePickerInCode(client: RemoteClient): Outcome<Unit> {
    val view = client.inspect().orStop { return it }
    if (view.elements.none { it.visible && it.label == PICKER_SEARCH_LABEL }) return ok(Unit)
    client.act(Intent.Key("escape")).orStop { return it }
    return ok(Unit)
}

/** Press Code's own Stop while the helper works. */
suspend fun stopCode(client: RemoteClient): Outcome<Unit> {
    val view = client.inspect().orStop { return it }
    val stop = codeScreen(view)?.composer?.stop ?: return fail(ErrorCode.InvalidRequest, "The helper is not working on your computer right now.")
    client.act(Intent.Click(stop.ref())).orStop { return it }
    return ok(Unit)
}

/**
 * Show the open project's `Review changes` panel. The bar of a very narrow window there has no room
 * for its button, and then it is in the project's settings, which close for it.
 */
suspend fun openCodeReview(client: RemoteClient, back: CodeWayBack = CodeWayBack()): Outcome<InspectResult> {
    val view = codeSessionPage(client, back, uncovered = true).orStop { return it }
    if (back.astray) return ok(view)
    val screen = codeScreen(view) ?: return fail(ErrorCode.InvalidRequest, "Code is not showing on your computer.")
    if (screen.review != null) return ok(view)
    var button = screen.bar.review
    if (button == null && screen.more == null) screen.bar.more?.let { more ->
        val settings = openInCode(client, more) { it.more }.orStop { return it }
        button = codeScreen(settings)?.bar?.review
        // An older computer has it in neither, and what was opened to look for it is closed again.
        if (button == null) closeCodeMore(client, chooser = false, modes = false).orStop { return it }
    }
    return openInCode(client, button ?: return fail(ErrorCode.InvalidRequest, "Review changes is not reachable from this screen on your computer.")) { it.review }
}

/** How often it is looked for what was asked for here and left again, as it can come up there only now. */
private const val CLOSE_LOOKS = 3

/**
 * The button that closed [part] on the computer, or null when it was not open: nothing is pressed when
 * somebody there was quicker. [chooser]: a list that is open in it closes first.
 */
private suspend fun pressedToClose(client: RemoteClient, part: CodeOver, chooser: Boolean = false, looks: Int = CLOSE_LOOKS): Outcome<UiElement?> {
    var refused: Outcome.Failed? = null
    repeat(looks) { look ->
        if (look > 0) delay(LOOK_MS)
        val button = codeScreen(client.inspect().orStop { return it })?.let(part::button)
        refused = null
        if (button != null) {
            if (chooser) closePickerInCode(client).orStop { return it }
            when (val pressed = pressInCode(client, button.ref(), part)) {
                is Outcome.Ok -> return ok(button)
                // Something changed there. It is closed, or the next look finds it.
                is Outcome.Failed -> if (pressed.code == ErrorCode.StaleObservation) refused = pressed else return pressed
            }
        }
    }
    return refused ?: ok(null)
}

private suspend fun closeCodePart(client: RemoteClient, part: CodeOver): Outcome<Unit> {
    pressedToClose(client, part).orStop { return it }
    return ok(Unit)
}

/** Close Review changes on the computer, so that it does not cover what comes next. What is closed there already stays closed. */
suspend fun closeCodeReview(client: RemoteClient): Outcome<Unit> = closeCodePart(client, CodeOver.Review)

/**
 * Compare the open project with [base], a branch or a commit. Empty is the last commit, and says so
 * to the computer: what its box still held would be compared again otherwise. Nothing is compared
 * when the box could not be filled.
 */
suspend fun compareInReview(client: RemoteClient, box: ElementRef, compare: ElementRef?, base: String): Outcome<Unit> {
    fillCodeBox(client, box, base.trim()).orStop { return it }
    return if (compare != null) pressInCode(client, compare) else ok(Unit)
}

/** Show the open project's settings. */
suspend fun openCodeMore(client: RemoteClient, back: CodeWayBack = CodeWayBack()): Outcome<InspectResult> {
    val view = codeSessionPage(client, back, uncovered = true).orStop { return it }
    if (back.astray) return ok(view)
    val screen = codeScreen(view) ?: return fail(ErrorCode.InvalidRequest, "Code is not showing on your computer.")
    if (screen.more != null) return ok(view)
    val button = screen.bar.more ?: return fail(ErrorCode.InvalidRequest, "The settings are not reachable from this screen on your computer.")
    return openInCode(client, button) { it.more }
}

/**
 * Close the project's settings on the computer, and first what was opened in them from here: a
 * chooser, or the list of how much the helper may do. What is closed there already stays closed.
 */
suspend fun closeCodeMore(client: RemoteClient, chooser: Boolean, modes: Boolean): Outcome<Unit> {
    if (chooser) closePickerInCode(client).orStop { return it }
    if (modes) closeCodeModes(client).orStop { return it }
    return closeCodePart(client, CodeOver.More)
}

/** Show where the open project runs, when that is a board. */
suspend fun openCodeConnect(client: RemoteClient, back: CodeWayBack = CodeWayBack()): Outcome<InspectResult> {
    val view = codeSessionPage(client, back, uncovered = true).orStop { return it }
    if (back.astray) return ok(view)
    val screen = codeScreen(view) ?: return fail(ErrorCode.InvalidRequest, "Code is not showing on your computer.")
    if (screen.whereRuns != null) return ok(view)
    val button = screen.bar.runsOn ?: return fail(ErrorCode.InvalidRequest, "Where this project runs is not reachable from this screen on your computer.")
    return openInCode(client, button.element) { it.whereRuns }
}

/**
 * Close it on the computer, with a list of boards that is open in it. The button that opened it
 * closes it too. That one goes when `No board` was chosen, and then More takes its place and closes.
 */
suspend fun closeCodeConnect(client: RemoteClient): Outcome<Unit> {
    val button = pressedToClose(client, CodeOver.Connect, chooser = true).orStop { return it }
    if (button == null || button.label?.startsWith("Runs on ") == true) return ok(Unit)
    pressedToClose(client, CodeOver.More, looks = LOOKS).orStop { return it }
    return ok(Unit)
}

/** The computer takes the address of the board when Enter is pressed in its box. */
suspend fun setBoardAddress(client: RemoteClient, box: ElementRef, address: String): Outcome<Unit> {
    fillInCode(client, box, address).orStop { return it }
    client.act(Intent.Key("enter")).orStop { return it }
    return ok(Unit)
}

/**
 * Give the open session a name as a person does there: Rename opens the box over its conversation
 * (unless it is open already), the name in it is replaced and Save name is pressed.
 *
 * @param session the one the name was written for.
 */
suspend fun renameCodeSession(client: RemoteClient, session: String?, name: String): Outcome<Unit> {
    if (name.isBlank()) return fail(ErrorCode.InvalidRequest, "Write a name first.")
    var view = client.inspect().orStop { return it }
    val screen = codeScreen(view)
    if (screen == null || view.codeSession != session) return gone()
    if (screen.naming == null) {
        val button = screen.sessionHeading?.rename ?: return fail(ErrorCode.InvalidRequest, "Renaming is not available on your computer right now.")
        view = openInCode(client, button) { it.naming }.orStop { return it }
    }
    val box = codeScreen(view)?.naming ?: return fail(ErrorCode.InvalidRequest, "The name box did not open on your computer.")
    return fillInCode(client, box.box.ref(), name, box.save.ref())
}

/** Close the list of how much the helper may do, also when it comes up only now. Chooses nothing. */
suspend fun closeCodeModes(client: RemoteClient): Outcome<Unit> = closeCodePart(client, CodeOver.Modes)

/** Show `Git branches, worktrees and history` on the computer. */
suspend fun openCodeGitMap(client: RemoteClient): Outcome<InspectResult> {
    val view = openCodePage(client).orStop { return it }
    val screen = codeScreen(view) ?: return fail(ErrorCode.InvalidRequest, "Code is not showing on your computer.")
    if (screen.gitMap != null) return ok(view)
    val button = screen.bar.git ?: return fail(ErrorCode.InvalidRequest, "Git is not reachable from this screen on your computer.")
    client.act(Intent.Click(button.ref())).orStop { return it }
    return client.inspect()
}

/**
 * Put [text] in a box of Code's More (the agent's name, a save message) in place of what
 * it holds, then press [then] (Save name, Commit…) when given. Nothing is pressed when the
 * typing fails, so a half-typed name is never saved.
 */
suspend fun fillInCode(client: RemoteClient, field: ElementRef, text: String, then: ElementRef? = null): Outcome<Unit> {
    val words = text.replace("\u0000", "").trim()
    if (words.isEmpty()) return fail(ErrorCode.InvalidRequest, "Write something first.")
    val view = client.inspect().orStop { return it }
    val box = resolveElement(field, view) ?: return gone()
    for (step in listOf(Intent.Click(box.ref()), Intent.Key("secondary-a"), Intent.Key("backspace"))) client.act(step).orStop { return it }
    for (step in planTyping(words)) client.act(step).orStop { return it }
    return if (then != null) pressInCode(client, then) else ok(Unit)
}
