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
private fun covered(view: InspectResult, row: UiElement): Boolean = view.elements.any {
    it !== row && it.visible && it.role == "Button" && !contains(row, it) && overlaps(row, it)
}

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

/** Show Sovra's chat (the conversation and its chat box) if another page is open. */
suspend fun openChatPage(client: RemoteClient): Outcome<InspectResult> {
    for (attempt in 0..MAX_CHAT_SCROLLS) {
        val view = client.inspect().orReturn { return it }
        if (findComposer(view) != null) return ok(view)
        findNavigation(view, "Chat")?.let { nav ->
            client.act(Intent.Click(nav.ref())).orReturn { return it }
            return client.inspect()
        }
        if (attempt == MAX_CHAT_SCROLLS) break
        val hidden = view.elements.firstOrNull { !it.visible && it.role == "Button" && it.label == "Chat" } ?: break
        val anchor = pages(view, alignedWith = hidden).firstOrNull {
            it.disabled != true && it.bounds.y > hidden.bounds.y && !covered(view, it)
        } ?: break
        client.act(Intent.Scroll(anchor.ref(), 8)).orReturn { return it }
    }
    return fail(ErrorCode.InvalidRequest, "Open Chat in the sidebar on your computer, then try again.")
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

/**
 * Send a chat message through Sovra's real chat box. Uses the atomic 1-round-trip
 * `send_chat` action first, and falls back transparently to the multi-step typing flow
 * (held under User priority so background polls cannot interleave) when paired with an
 * older computer. `partial` on failure says the message may already be in the box or
 * waiting for review on the computer.
 */
suspend fun sendChatMessage(client: RemoteClient, text: String, attachmentChat: String? = null): Pair<Outcome<Unit>, Boolean> {
    val message = text.replace("\u0000", "")
    if (message.isBlank()) return fail(ErrorCode.InvalidRequest, "Write a message first.") to false
    if (client.supportsAtomicSend != false) {
        when (val atomic = client.sendChat(message, attachmentChat, expectAttachments = attachmentChat != null)) {
            is Outcome.Ok -> {
                val notice = atomic.value.notice
                return if (notice != null) fail(ErrorCode.InvalidRequest, explainNotice(notice)) to true
                else ok(Unit) to false
            }
            is Outcome.Failed -> {
                if (atomic.code != ErrorCode.InvalidRequest || client.supportsAtomicSend != false) {
                    return atomic to (atomic.code == ErrorCode.OutcomeUnknown)
                }
            }
        }
    }
    return client.withUserPriority { sendChatMessageLegacy(client, message, attachmentChat) }
}

private suspend fun sendChatMessageLegacy(
    client: RemoteClient,
    message: String,
    attachmentChat: String?,
): Pair<Outcome<Unit>, Boolean> {
    val page = if (attachmentChat == null) openChatPage(client) else client.inspect()
    if (page is Outcome.Failed) return page to false
    val composer = findComposer((page as Outcome.Ok).value)
        ?: return fail(ErrorCode.InvalidRequest, "There is no chat box on screen. Open a chat on your computer first.") to false
    // The phone's text is the whole message: clear anything left in the chat box there first.
    for (step in listOf(Intent.Click(composer.ref()), Intent.Key("secondary-a"), Intent.Key("backspace"))) {
        val result = client.act(step, attachmentChat)
        if (result is Outcome.Failed) return result to false
    }
    var typedAny = false
    for (step in planTyping(bareCommand(message))) {
        val result = client.act(step, attachmentChat)
        if (result is Outcome.Failed) return result to (typedAny || result.code == ErrorCode.OutcomeUnknown)
        typedAny = true
    }
    val sent = client.act(Intent.Key("enter"), attachmentChat)
    if (sent is Outcome.Failed) {
        return fail(sent.code, "Your text is in the chat box on your computer but may not be sent: ${sent.message}") to true
    }
    if (message.trimStart().startsWith('@')) {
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
    return ok(Unit) to false
}

/** Type into one particular field on the computer (a form box, a search box), without pressing Enter. */
suspend fun typeInto(client: RemoteClient, field: UiElement, text: String): Outcome<Unit> {
    val message = text.replace("\u0000", "")
    if (message.isEmpty()) return fail(ErrorCode.InvalidRequest, "Write something first.")
    client.act(Intent.Click(field.ref())).orReturn { return it }
    for (step in planTyping(message)) client.act(step).orReturn { return it }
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
 * edge, so that is scrolled wholly into the window first: Sovra presses the middle of what
 * shows of a control, and part of it could be under something else.
 */
suspend fun pressOnPage(client: RemoteClient, element: ElementRef): Outcome<Unit> {
    repeat(MAX_PAGE_STEPS) {
        val view = client.inspect().orReturn { return it }
        val target = resolveElement(element, view)
            ?: return fail(ErrorCode.StaleObservation, "That is no longer on your computer's screen. Look again.")
        if (target.disabled == true) return fail(ErrorCode.InvalidRequest, "That is not available on your computer right now.")
        val frame = pageScroller(view)
        val lines = frame?.let { linesToReveal(it, target) } ?: 0
        if (frame == null || lines == 0) {
            if (!target.visible) return fail(ErrorCode.InvalidRequest, "That is hidden on your computer right now.")
            client.act(Intent.Click(target.ref())).orReturn { return it }
            return ok(Unit)
        }
        client.act(Intent.Scroll(frame.ref(), lines)).orReturn { return it }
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
