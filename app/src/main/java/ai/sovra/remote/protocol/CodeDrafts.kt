/*
 * What a person wrote in Code and has not sent yet: a message, an answer in their own words, the
 * folder for a new project. It belongs to its session and to the step it answers, and it is still
 * there after another page, a fold, a turn of the phone or a new connection. Nothing goes to another
 * step or session by itself. Pure: `store.drafts` holds the words.
 */
package ai.sovra.remote.protocol

/** [words] that did not go out, under what was written meanwhile, on a line of their own. */
fun underDraft(draft: String, words: String): String = when {
    words.isBlank() -> draft
    draft.isBlank() -> words
    else -> draft.trimEnd() + "\n" + words
}

/** Between the parts of what is noted of a step. No label has it. */
private const val PART = "\u0000"

/** What one session holds. [kept] outlives every page. */
class CodeDrafts(private val kept: MutableMap<String, String>, val session: String?) {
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
     * there, what it asked, and what it is called here ([stepOf]). Null when none was seen since the app started.
     */
    var seen: String?
        get() = kept[waits]
        set(step) {
            if (step == null) kept.remove(waits) else kept[waits] = step
        }

    /**
     * What [step] is called here, for as long as it waits and whatever it asks. With a new connection the computer
     * calls all its controls anew. A step that asks the same then is still the one that waited, and keeps its name.
     * Within one connection it is the next step, which only asks the same.
     *
     * @param connection [InspectResult.connection] of the view that shows the step.
     */
    fun stepOf(step: CodeEntry.Step, connection: Long): String {
        val over = connection.toString()
        val target = step.element.target
        val asks = asks(step)
        val last = seen?.split(PART, limit = 4)?.takeIf { it.size == 4 && if (it[0] == over) it[1] == target else it[2] == asks }
        val name = last?.get(3) ?: "$over|$target"
        seen = listOf(over, target, asks, name).joinToString(PART)
        return name
    }

    /** The name under which the answer to [step] is kept: one step can ask several questions in turn. */
    fun nameOf(step: CodeEntry.Step, connection: Long) = "$answers${stepOf(step, connection)}|${asks(step)}"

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
        // Not null: that would be an app that has seen nothing yet.
        if (waiting == null) seen = ""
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
