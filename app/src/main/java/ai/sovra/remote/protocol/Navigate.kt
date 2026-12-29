/*
 * Moves around Sovra on the computer the way a person would, and sends chat messages
 * through its real chat box. Every step is a real, revision-guarded click or keystroke;
 * a failed step stops the flow and nothing is replayed.
 */
package ai.sovra.remote.protocol


private fun overlaps(a: UiElement, b: UiElement): Boolean {
    val p = a.bounds
    val q = b.bounds
    return p.x < q.x + q.width && q.x < p.x + p.width && p.y < q.y + q.height && q.y < p.y + p.height
}

/** Another control (e.g. the sidebar footer) sits over part of this one, so its centre may not be clickable. */
private fun coveringButton(view: InspectResult, row: UiElement): UiElement? = view.elements.firstOrNull {
    it !== row && it.visible && it.role == "Button" && !contains(row, it) && overlaps(row, it)
}

private fun covered(view: InspectResult, row: UiElement): Boolean = coveringButton(view, row) != null

private val OVERLAY_EXIT_LABELS = listOf("Back to Knowledge", "Close map", "Back to Plugins")

private const val MAX_CHAT_SCROLLS = 8

private inline fun <T> Outcome<T>.orReturn(block: (Outcome.Failed) -> Nothing): T = when (this) {
    is Outcome.Ok -> value
    is Outcome.Failed -> block(this)
}

/** Replace the text in a text box on the computer (empty clears it). */
private suspend fun fillBox(client: RemoteClient, box: UiElement, query: String): Outcome<Unit> {
    // "secondary" is Cmd on macOS and Ctrl elsewhere (GPUI keystroke syntax).
    for (step in listOf(Intent.Click(box.ref()), Intent.Key("secondary-a"), Intent.Key("backspace"))) {
        client.act(step).orReturn { return it }
    }
    val text = query.replace("\u0000", "").trim()
    if (text.isNotEmpty()) client.act(Intent.Type(text)).orReturn { return it }
    return ok(Unit)
}

private fun chatSearchBox(view: InspectResult) = view.elements.firstOrNull { it.visible && it.label == CHAT_SEARCH_LABEL }

/** Filter Sovra's chat list by words in the title (empty shows every chat again). */
suspend fun searchChats(client: RemoteClient, query: String): Outcome<InspectResult> {
    val view = client.inspect().orReturn { return it }
    val box = chatSearchBox(view) ?: return fail(ErrorCode.InvalidRequest, "The chat list is not showing on your computer.")
    fillBox(client, box, query).orReturn { return it }
    return client.inspect()
}

/** Scroll Sovra's chat list so older chats come into view. */
suspend fun moreChats(client: RemoteClient): Outcome<InspectResult> {
    val view = client.inspect().orReturn { return it }
    val anchor = chatList(view).filter { it.shown && !covered(view, it.element) }.lastOrNull()?.element
        ?: return fail(ErrorCode.InvalidRequest, "The chat list is not showing on your computer.")
    client.act(Intent.Scroll(anchor.ref(), -6)).orReturn { return it }
    return client.inspect()
}

/**
 * Open a chat from Sovra's sidebar by its title. A row outside the scrolled list, or
 * half-hidden under the footer (Inspect reports unclipped bounds), is scrolled into view
 * over a fully visible row first; a chat that is not rendered at all is found by search.
 */
suspend fun openConversation(client: RemoteClient, title: String): Outcome<Unit> {
    var searched = false
    var expanded = false
    var changedFilter = false
    for (attempt in 0..MAX_CHAT_SCROLLS) {
        val view = client.inspect().orReturn { return it }
        // Saved history is available even when the computer's sidebar is collapsed.
        // Expand through its real control once; never toggle it repeatedly on failure.
        val expand = findNavigation(view, "Expand sidebar and chat history")
        if (!expanded && chatSearchBox(view) == null && chatList(view).isEmpty() && expand != null) {
            client.act(Intent.Click(expand.ref())).orReturn { return it }
            expanded = true
            continue
        }
        val rows = chatList(view)
        val row = rows.firstOrNull { it.title == title }
        val anchor = rows.firstOrNull { it.shown && !covered(view, it.element) }?.element
        if (row != null && row.shown && !covered(view, row.element)) {
            client.act(Intent.Click(row.element.ref())).orReturn { return it }
            if (searched) {
                // Show the whole list again; the chat stays open.
                (client.inspect() as? Outcome.Ok)?.value?.let(::chatSearchBox)?.let { fillBox(client, it, "") }
            }
            return ok(Unit)
        }
        if (row != null && anchor != null && attempt < MAX_CHAT_SCROLLS) {
            val down = row.element.bounds.y > anchor.bounds.y
            client.act(Intent.Scroll(anchor.ref(), if (down) -2 else 2)).orReturn { return it }
            continue
        }
        if (searched) {
            // Records include both personal and scheduled chats; the sidebar shows one kind.
            // Try the other history filter once, scoped to the history's own control group.
            val group = view.elements.firstOrNull { it.visible && it.role == "RadioGroup" && it.label == "Filter conversations" }
            val other = group?.let { container ->
                view.elements.firstOrNull {
                    it.visible && it.disabled != true && it.role == "Button" && it.selected == false &&
                        (it.label == "Chats" || it.label == "Scheduled") && contains(container, it)
                }
            }
            if (!changedFilter && other != null) {
                client.act(Intent.Click(other.ref())).orReturn { return it }
                changedFilter = true
                continue
            }
            break
        }
        val box = chatSearchBox(view) ?: break
        fillBox(client, box, title).orReturn { return it }
        searched = true
    }
    return fail(ErrorCode.InvalidRequest, "Could not open that chat from your computer’s current screen. Show its chat history and try again.")
}

/** A deliberate tap on the Chat bubble or New chat starts one fresh conversation. */
suspend fun startFreshChat(client: RemoteClient): Outcome<Delivered> {
    var view = openChatPage(client).orReturn { return it }
    if (view.chatProject != null) view = openSidebarPage(client, id = "Chat").orReturn { return it }
    if (findNavigation(view, NEW_CHAT_LABEL) == null) {
        val expand = findNavigation(view, "Expand sidebar and chat history")
        if (expand != null) {
            client.act(Intent.Click(expand.ref())).orReturn { return it }
            view = client.inspect().orReturn { return it }
        }
    }
    val button = findNavigation(view, NEW_CHAT_LABEL)
        ?: return fail(ErrorCode.InvalidRequest, "Could not start a new chat on your computer.")
    return client.act(Intent.Click(button.ref()))
}

/**
 * Open any desktop sidebar page by canonical `id` (and optional localized `label`),
 * exiting a full-window overlay once if needed and scrolling the sidebar bidirectionally
 * until the entry is visible and uncovered.
 */
suspend fun openSidebarPage(client: RemoteClient, id: String, label: String? = null): Outcome<InspectResult> {
    val wanted = label?.trim()?.takeIf { it.isNotEmpty() } ?: id
    var exitedOverlay = false
    fun matches(el: UiElement): Boolean {
        if (el.role != "Button" || el.disabled == true) return false
        val text = el.label?.trim().orEmpty()
        if (text.isEmpty()) return false
        return text.equals(id, ignoreCase = true) || (!label.isNullOrBlank() && text.equals(label.trim(), ignoreCase = true))
    }
    fun findTarget(view: InspectResult): UiElement? {
        val nav = sidebarPages(view, includeHidden = true)
        nav.firstOrNull { it.visible && matches(it) }?.let { return it }
        nav.firstOrNull { matches(it) }?.let { return it }
        val navScroller = sidebarScroller(view)
        if (navScroller != null) {
            view.elements.firstOrNull { it.visible && matches(it) && within(navScroller, it) }?.let { return it }
            view.elements.firstOrNull { matches(it) && within(navScroller, it) }?.let { return it }
        }
        view.elements.firstOrNull { it.visible && matches(it) }?.let { return it }
        return view.elements.firstOrNull { matches(it) }
    }

    for (attempt in 0..MAX_CHAT_SCROLLS) {
        val view = client.inspect().orReturn { return it }
        if (view.activeTab != null && view.activeTab.equals(id, ignoreCase = true)) return ok(view)
        val navScroller = sidebarScroller(view)
        val navAll = sidebarPages(view, includeHidden = true)
        val target = findTarget(view)
        if (!exitedOverlay && navAll.isEmpty() && target == null) {
            val exit = view.elements.firstOrNull { el ->
                el.visible && el.disabled != true && el.role == "Button" &&
                    OVERLAY_EXIT_LABELS.any { el.label?.trim().equals(it, ignoreCase = true) } &&
                    !covered(view, el)
            }
            if (exit != null) {
                client.act(Intent.Click(exit.ref())).orReturn { return it }
                exitedOverlay = true
                continue
            }
        }
        val insideNav = target != null && (navScroller == null || linesToReveal(navScroller, target) == 0)
        if (target != null && target.visible && !covered(view, target) && insideNav) {
            client.act(Intent.Click(target.ref())).orReturn { return it }
            return client.inspect()
        }
        if (attempt == MAX_CHAT_SCROLLS) break
        val anchor = (if (target != null) pages(view, alignedWith = target) else emptyList())
            .ifEmpty { pages(view) }
            .firstOrNull { it.disabled != true && !covered(view, it) }
        val scrollTarget = navScroller?.takeIf { it.visible && it.disabled != true } ?: anchor ?: break
        val down = when {
            target != null && navScroller != null -> {
                val lines = linesToReveal(navScroller, target)
                when {
                    lines > 0 -> false
                    lines < 0 -> true
                    else -> target.bounds.y >= navScroller.bounds.y + navScroller.bounds.height / 2.0
                }
            }
            target != null && anchor != null -> target.bounds.y > anchor.bounds.y
            else -> attempt < MAX_CHAT_SCROLLS / 2
        }
        client.act(Intent.Scroll(scrollTarget.ref(), if (down) -8 else 8)).orReturn { return it }
    }
    return fail(ErrorCode.InvalidRequest, "Open $wanted in the sidebar on your computer, then try again.")
}

/** Show Sovra's chat (the conversation and its chat box) if another page is open. */
suspend fun openChatPage(client: RemoteClient): Outcome<InspectResult> {
    val view = client.inspect().orReturn { return it }
    if (findComposer(view) != null) return ok(view)
    return openSidebarPage(client, id = "Chat")
}

/** Split text into typeable chunks: newlines become Shift+Enter, chunks fit the 4 KiB limit. */
fun planTyping(text: String): List<Intent> {
    val steps = mutableListOf<Intent>()
    text.replace("\r\n", "\n").replace('\r', '\n').split('\n').forEachIndexed { index, line ->
        if (index > 0) steps += Intent.Key("shift-enter")
        val chunk = StringBuilder()
        var offset = 0
        while (offset < line.length) {
            val next = line.offsetByCodePoints(offset, 1)
            val character = line.substring(offset, next)
            if (utf8Length(chunk.toString() + character) > MAX_TEXT_BYTES) {
                steps += Intent.Type(chunk.toString())
                chunk.clear()
            }
            chunk.append(character)
            offset = next
        }
        if (chunk.isNotEmpty()) steps += Intent.Type(chunk.toString())
    }
    return steps
}

/**
 * A lone "/table" leaves Sovra's `/` menu open, where Enter only completes the name.
 * A trailing space closes the menu, so Enter runs the skill (or Sovra explains what it needs).
 */
fun bareCommand(text: String): String = if (Regex("^\\s*/[A-Za-z0-9-]+$").matches(text)) "$text " else text

private val projectChatCommands = setOf(
    "/note", "/project-note", "/todo", "/project-task", "/project-todo",
    "/project-meeting", "/new-meeting", "/project-help", "/project-commands",
    "/record", "/project-record",
)

internal fun isProjectChatRequest(text: String): Boolean {
    val input = text.trimStart()
    return input.startsWith('@') || (input.startsWith('/') &&
        input.takeWhile { !it.isWhitespace() }.lowercase() in projectChatCommands)
}

/**
 * Send a chat message through Sovra's real chat box. Uses the atomic 1-round-trip
 * `send_chat` action first, and falls back transparently to the multi-step typing flow
 * (held under User priority so background polls cannot interleave) when paired with an
 * older computer. `partial` on failure says the message may already be in the box or
 * waiting for review on the computer.
 *
 * @param inChat the only chat it is meant for: the computer refuses it while another one is open.
 * @param seen the last look before it, which tells what the person had said until then.
 * @return what the computer says became of a message that it took, or null when it was simply sent.
 */
suspend fun sendChatMessage(
    client: RemoteClient, text: String, attachmentChat: String? = null, inChat: String? = null, seen: InspectResult? = null, projectChat: String? = null,
): Pair<Outcome<SaidOfMessage?>, Boolean> {
    val message = text.replace("\u0000", "")
    if (message.isBlank()) return fail(ErrorCode.InvalidRequest, "Write a message first.") to false
    if (client.supportsAtomicSend != false) {
        when (val atomic = client.sendChat(message, projectChat ?: attachmentChat ?: inChat, expectAttachments = attachmentChat != null)) {
            is Outcome.Ok -> return client.whatBecameOf(atomic.value, message, seen)
            is Outcome.Failed -> {
                if (atomic.code != ErrorCode.InvalidRequest || client.supportsAtomicSend != false) {
                    return atomic to (atomic.code == ErrorCode.OutcomeUnknown)
                }
            }
        }
    }
    if (projectChat != null) return fail(ErrorCode.InvalidRequest, "Shorten this message or update Sovra on your computer to send in a project chat.") to false
    return client.withUserPriority { sendChatMessageLegacy(client, message, attachmentChat) }
}

/**
 * What the computer says of a message, in its own words.
 *
 * - [SendResult.notice]: it was not sent, or nothing was started. The words stay the person's to
 *   send.
 * - [SendResult.told]: it was taken. Sent again it would be answered twice.
 * - Neither: it went out, and there is nothing to say.
 *
 * A computer from before `told` says nothing of a message that it took, so the same holds there.
 */
private suspend fun RemoteClient.whatBecameOf(sent: SendResult, message: String, seen: InspectResult?): Pair<Outcome<SaidOfMessage?>, Boolean> {
    if (sent.notice != null) return fail(ErrorCode.InvalidRequest, explainNotice(sent.notice)) to true
    val told = sent.told ?: return ok(null) to false
    return ok(SaidOfMessage(told, sent.session?.let { stillToCome(message, it, seen) })) to false
}

/**
 * A message that was taken and is not in the [chat] yet, to be looked for there. One that waits for
 * an AI stands in the chat from the start, and nothing is being answered there.
 */
private suspend fun RemoteClient.stillToCome(message: String, chat: String, seen: InspectResult?): WaitingMessage? {
    val now = (inspect() as? Outcome.Ok)?.value?.takeIf { it.chatSession == chat }
    if (now != null && isQuiet(now)) return null
    val before = seen?.takeIf { it.chatSession == chat }?.let { view -> transcript(view).messages.lastOrNull(Message::fromYou)?.id }
    val sent = WaitingMessage(chat, message.withoutCommand(), message.trim(), before)
    val newest = (newestSaid(chat) as? Outcome.Ok)?.value ?: return sent
    return if (sent.cameInto(newest) == true) null else sent.copy(after = newest.said.lastOrNull()?.id)
}

/** A command can stand in the chat without its name. */
private fun String.withoutCommand() = trim().let { if (it.startsWith("/")) it.dropWhile { char -> !char.isWhitespace() }.trim().ifEmpty { it } else it }

/**
 * Whether one look shows that nothing is being answered in the open chat. The computer names its open
 * chat on every page, but only where the chat's own message box is in sight would **Stop** stand
 * there as well.
 */
internal fun isQuiet(view: InspectResult) =
    view.elements.any { it.visible && it.composerAction == "send" } && findStop(view) == null && transcript(view).working == null

/**
 * In which chat it is certain that nothing is being answered. One look can fall between the end of
 * an answer and the message that waited for it, so it takes two, one after the other. Another page,
 * another chat, an answer, and whatever the person sends in between start the count anew.
 */
internal class QuietLooks {
    private var chat: String? = null
    private var sure: String? = null
    private var counted: Any? = null
    private var turn = 0

    /** Before a look, to be given to [after]: what it sees may be older than what happens meanwhile. */
    fun begin(): Int = turn

    fun anew() {
        chat = null
        sure = null
        turn += 1
    }

    /** @param look [RemoteClient.lastLook]. Two parts of the app can have waited for the same one, and it counts once. */
    fun after(view: InspectResult, begun: Int, look: Any): String? {
        if (begun != turn) return null
        if (look === counted) return sure
        counted = look
        val before = chat
        chat = view.chatSession?.takeIf { isQuiet(view) }
        sure = chat?.takeIf { it == before }
        return sure
    }
}

/** @property waits the message, when it is not in the chat yet and is sent by itself later. */
data class SaidOfMessage(val words: String, val waits: WaitingMessage? = null)

/** @property said the person's own, oldest first. @property fromTheStart nothing was said before them. */
internal data class NewestSaid(val said: List<Said>, val fromTheStart: Boolean)

/** One message of the person in a chat, by the computer's records. */
internal data class Said(val id: String, val text: String) {
    fun has(words: String) = flat(words) in flat(text)

    private fun flat(text: String) = text.split(Regex("\\s+")).filter(String::isNotEmpty).joinToString(" ")
}

/**
 * A message that the computer keeps until it is done answering.
 *
 * @property words as they will stand in the chat.
 * @property text all that was sent, to give it back.
 * @property after what the person had said last in that chat, by its name. Null when that is not known.
 */
data class WaitingMessage(val chat: String, val words: String, val text: String = words, val after: String? = null) {
    /**
     * Whether it is in the chat by now, wherever it stands among what was said since. Null when nobody
     * can say: more was said there since than was read.
     */
    internal fun cameInto(newest: NewestSaid): Boolean? {
        val last = newest.said.indexOfFirst { it.id == after }
        return if (newest.said.drop(last + 1).any { it.has(words) }) true else if (last < 0 && !newest.fromTheStart) null else false
    }
}

private suspend fun sendChatMessageLegacy(
    client: RemoteClient,
    message: String,
    attachmentChat: String?,
): Pair<Outcome<SaidOfMessage?>, Boolean> {
    val page = if (attachmentChat == null) openChatPage(client) else client.inspect()
    if (page is Outcome.Failed) return page to false
    val composer = findComposer((page as Outcome.Ok).value)
        ?: return fail(ErrorCode.InvalidRequest, "There is no chat box on screen. Open a chat on your computer first.") to false
    // The phone's text is the whole message: clear anything left in the chat box there first.
    for (step in listOf(Intent.Click(composer.ref()), Intent.Key("secondary-a"), Intent.Key("backspace"))) {
        val result = client.actInChat(step, attachmentChat)
        if (result is Outcome.Failed) return result to false
    }
    var typedAny = false
    for (step in planTyping(bareCommand(message))) {
        val result = client.actInChat(step, attachmentChat)
        if (result is Outcome.Failed) return result to (typedAny || result.code == ErrorCode.OutcomeUnknown)
        typedAny = true
    }
    val sent = client.actInChat(Intent.Key("enter"), attachmentChat)
    if (sent is Outcome.Failed) {
        return fail(sent.code, "Your text is in the chat box on your computer but may not be sent: ${sent.message}") to true
    }
    if (isProjectChatRequest(message)) {
        // Enter can leave the message in the desktop composer. Let it render the
        // explanation, then read once. A lost reply must never repeat Enter.
        val before = (sent as Outcome.Ok).value.before
        kotlinx.coroutines.delay(200)
        val after = client.inspect().orReturn {
            return fail(ErrorCode.OutcomeUnknown, "I couldn’t confirm the message. Check your computer before sending again.") to true
        }
        val notice = after.attachmentNotice?.takeUnless { it == before.attachmentNotice }
            ?: if (findComposer(after) != null) skillNotice(after, before) else null
        if (notice != null) return fail(ErrorCode.InvalidRequest, explainNotice(notice)) to true
    }
    return ok(null) to false
}

/** Type into one particular field on the computer (a form box, a search box), without pressing Enter. */
suspend fun typeInto(client: RemoteClient, field: UiElement, text: String): Outcome<Unit> {
    val message = text.replace("\u0000", "")
    if (message.isEmpty()) return fail(ErrorCode.InvalidRequest, "Write something first.")
    client.act(Intent.Click(field.ref())).orReturn { return it }
    for (step in planTyping(message)) client.act(step).orReturn { return it }
    return ok(Unit)
}

/**
 * Scroll `field` into view against a fresh inspection, click it, clear existing text,
 * and type `text` (converting newlines to Shift+Enter). Passing `""` clears the field.
 */
suspend fun fillField(client: RemoteClient, field: ElementRef, text: String): Outcome<Unit> {
    val clean = text.replace("\u0000", "")
    pressOnPage(client, field).orReturn { return it }
    client.act(Intent.Key("secondary-a")).orReturn { return it }
    client.act(Intent.Key("backspace")).orReturn { return it }
    if (clean.isNotEmpty()) {
        for (step in planTyping(clean)) client.act(step).orReturn { return it }
    }
    return ok(Unit)
}

/** Press Sovra's visible Stop control; falls back to Escape when none is shown. */
suspend fun stopWork(client: RemoteClient): Outcome<Unit> {
    val view = client.inspect().orReturn { return it }
    val stop = findStop(view)
    val result = if (stop != null) client.act(Intent.Click(stop.ref())) else client.act(Intent.Key("escape"))
    return if (result is Outcome.Failed) result else ok(Unit)
}

private const val MAX_PAGE_STEPS = 12

/**
 * Press a control on an open page. A page read whole lists what is under the window's
 * edge, so enclosing scroll regions are scrolled outermost to innermost until the control
 * is wholly visible and uncovered before clicking.
 */
suspend fun pressOnPage(client: RemoteClient, element: ElementRef): Outcome<Unit> {
    repeat(MAX_PAGE_STEPS) {
        val view = client.inspect().orReturn { return it }
        val target = resolveElement(element, view)
            ?: return fail(ErrorCode.StaleObservation, "That is no longer on your computer's screen. Look again.")
        if (target.disabled == true) return fail(ErrorCode.InvalidRequest, "That is not available on your computer right now.")
        val scrollers = view.elements
            .filter { s ->
                val inX = target.bounds.x >= s.bounds.x - 1.0 &&
                    target.bounds.x + target.bounds.width <= s.bounds.x + s.bounds.width + 1.0
                val inY = !target.visible || (
                    target.bounds.y < s.bounds.y + s.bounds.height &&
                        target.bounds.y + target.bounds.height > s.bounds.y
                    )
                s !== target && s.visible && s.disabled != true && s.role == "ScrollView" &&
                    s.bounds.width > 0 && s.bounds.height > 0 && inX && inY
            }
            .sortedByDescending { it.bounds.width * it.bounds.height }
        val step = scrollers.firstNotNullOfOrNull { frame ->
            val lines = linesToReveal(frame, target)
            if (lines != 0) frame to lines else null
        }
        if (step != null) {
            client.act(Intent.Scroll(step.first.ref(), step.second)).orReturn { return it }
            return@repeat
        }
        val blocker = coveringButton(view, target)
        val innermost = scrollers.lastOrNull()
        if (target.visible && blocker != null && innermost != null) {
            val down = blocker.bounds.y >= target.bounds.y
            client.act(Intent.Scroll(innermost.ref(), if (down) -3 else 3)).orReturn { return it }
            return@repeat
        }
        if (!target.visible) return fail(ErrorCode.InvalidRequest, "That is hidden on your computer right now.")
        client.act(Intent.Click(target.ref())).orReturn { return it }
        return ok(Unit)
    }
    return fail(ErrorCode.InvalidRequest, "Could not bring that into view on your computer.")
}

/**
 * Choose in an open picker that does not name its choices: the words go in its search box
 * and Enter takes the first match. Nothing is typed if no picker is open.
 */
suspend fun typeChoice(client: RemoteClient, choice: String): Outcome<Unit> {
    val text = choice.replace("\u0000", "").trim()
    if (text.isEmpty()) return fail(ErrorCode.InvalidRequest, "Write the choice first.")
    val view = client.inspect().orReturn { return it }
    val search = openChooser(view)?.search
        ?: return fail(ErrorCode.InvalidRequest, "The list of choices is not open on your computer.")
    for (step in listOf(Intent.Click(search.ref())) + planTyping(text) + Intent.Key("enter")) client.act(step).orReturn { return it }
    return ok(Unit)
}

/** Close a picker that is open on the computer without changing it. Does nothing if none is. */
suspend fun closeChooser(client: RemoteClient): Outcome<Unit> {
    val view = client.inspect().orReturn { return it }
    if (openChooser(view) == null) return ok(Unit)
    client.act(Intent.Key("escape")).orReturn { return it }
    return ok(Unit)
}
