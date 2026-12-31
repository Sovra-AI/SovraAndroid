/*
 * What a person wrote in Code and has not sent yet: a message, an answer in their own words, the
 * folder for a new project. It belongs to its session and to the step it answers, and it is still
 * there after another page, a fold, a turn of the phone, a new connection or Android closing the app.
 * Nothing goes to another step or session by itself. Pure: `store.drafts` holds the words.
 */
package ai.sovra.remote.protocol

/** [words] that did not go out, under what was written meanwhile, on a line of their own. */
fun underDraft(draft: String, words: String): String = when {
    words.isBlank() -> draft
    draft.isBlank() -> words
    else -> draft.trimEnd() + "\n" + words
}

/** What Android keeps of a closed app has little room, and too much of it ends the app. This is in characters. */
private const val MAX_SAVED = 100_000

/** What [kept] has for Chat and Code, of all sessions: each name and then its words. What does not fit is left out, the longest first. */
fun savedWords(kept: Map<String, String>): List<String> {
    var room = MAX_SAVED
    return kept.entries.filter { it.key.startsWith("code") || it.key.startsWith("chat:") }.sortedBy { it.key.length + it.value.length }
        .takeWhile { (name, words) -> room -= name.length + words.length; room >= 0 }
        .flatMap { (name, words) -> listOf(name, words) }
}

/** Puts back what [savedWords] gave. What is there already is newer. */
fun bringBackWords(kept: MutableMap<String, String>, saved: List<String>) =
    saved.chunked(2).forEach { (name, words) -> if (name !in kept) kept[name] = words }

/** Between the parts of what is noted of a step. No label has it. */
private const val PART = "\u0000"

/** What one session holds. [kept] outlives every page. */
class CodeDrafts(private val kept: MutableMap<String, String>, session: String?) {
    private val messages = "code:$session"
    private val answers = "code-answer:$session:"
    private val waits = "code-waits:$session"

    /** The words in the message box. */
    var message: String
        get() = kept[messages].orEmpty()
        set(words) {
            if (words.isEmpty()) kept.remove(messages) else kept[messages] = words
        }

    /**
     * The step that waited here when it was looked at last: over which connection, what the computer called it
     * there, how many steps before it say the same, what it asked, and what it is called here ([stepOf]).
     */
    private var seen: String?
        get() = kept[waits]
        set(step) {
            if (step == null) kept.remove(waits) else kept[waits] = step
        }

    /**
     * What [step] is called here, for as long as it waits and whatever it asks. With a new connection the computer
     * calls all its controls anew. A step that asks the same then is still the one that waited, and keeps its name.
     * Within one connection it is the next step, which only asks the same. Over a new one it is the next step too when
     * more steps before it say the same than did: the one that waited was answered at the computer meanwhile. The
     * computer can also have left out the oldest ones since. Then nobody knows, and the words go to the message box.
     *
     * @param before [CodeConversation.sameBefore] of the view that shows the step.
     * @param connection [InspectResult.connection] of that view.
     */
    fun stepOf(step: CodeEntry.Step, before: Int, connection: Long): String {
        val over = connection.toString()
        val target = step.element.target
        val asks = asks(step)
        val same = "$before"
        val last = seen?.split(PART, limit = 5)?.takeIf { it.size == 5 && if (it[0] == over) it[1] == target else it[2] == same && it[3] == asks }
        val name = last?.get(4) ?: "$over|$target"
        seen = listOf(over, target, same, asks, name).joinToString(PART)
        return name
    }

    /** The name under which the answer to [step] is kept: one step can ask several questions in turn. */
    fun nameOf(step: CodeEntry.Step, before: Int, connection: Long) = "$answers${stepOf(step, before, connection)}|${asks(step)}"

    private fun asks(step: CodeEntry.Step) =
        listOf(step.element.label, step.question?.heading, step.question?.text, step.question?.options?.map { it.label }).joinToString("|")

    /** The answer in the person's own words to the step of that [name], or null while the box for it is closed. */
    fun answer(name: String): String? = kept[name]

    fun answer(name: String, words: String?) {
        if (words == null) kept.remove(name) else kept[name] = words
    }

    /** A message that did not arrive is back in the box, under what was written there meanwhile. */
    fun unsent(words: String) {
        message = underDraft(message, words)
    }

    /**
     * An answer to a step that waits no more has lost its place: it goes to the message box, where
     * the person sends it or takes it away.
     *
     * @param waiting the name of the step that waits now.
     * @return whether anything moved.
     */
    fun settle(waiting: String?): Boolean {
        if (waiting == null) seen = null
        val left = kept.keys.filter { it.startsWith(answers) && it != waiting }
        val words = left.mapNotNull(kept::remove).filter(String::isNotBlank)
        words.forEach(::unsent)
        return words.isNotEmpty()
    }
}

/** The folder typed for a new project, for the request that waits there ([request], or none). */
class CodeFolderDraft(private val kept: MutableMap<String, String>, request: String?) {
    private val key = "code-folder:${request.orEmpty()}"
    var folder: String?
        get() = kept[key]
        set(path) {
            if (path.isNullOrBlank()) kept.remove(key) else kept[key] = path
        }
}
