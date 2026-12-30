/*
 * What a person wrote in Code and has not sent yet: a message, an answer in their own words, the
 * folder for a new project. It belongs to its session and to the step it answers, and it is still
 * there after another page, a fold or a turn of the phone. Nothing goes to another step or session
 * by itself. Pure: `store.drafts` holds the words.
 */
package ai.sovra.remote.protocol

/** [words] that did not go out, under what was written meanwhile, on a line of their own. */
fun underDraft(draft: String, words: String): String = when {
    words.isBlank() -> draft
    draft.isBlank() -> words
    else -> draft.trimEnd() + "\n" + words
}

/** What one session holds. [kept] outlives every page. */
class CodeDrafts(private val kept: MutableMap<String, String>, session: String?) {
    private val messages = "code:$session"
    private val answers = "code-answer:$session:"

    /** The words in the message box. */
    var message: String
        get() = kept[messages].orEmpty()
        set(words) {
            if (words.isEmpty()) kept.remove(messages) else kept[messages] = words
        }

    /** The step and what it asks: one step can ask several questions in turn. */
    fun keyOf(step: CodeEntry.Step) = answers + listOf(
        step.element.ref(), step.question?.heading, step.question?.text, step.question?.options?.map { it.label },
    ).joinToString("|")

    /** The answer in the person's own words to [step], or null while the box for it is closed. */
    fun answer(step: CodeEntry.Step): String? = kept[keyOf(step)]

    fun answer(step: CodeEntry.Step, words: String?) {
        if (words == null) kept.remove(keyOf(step)) else kept[keyOf(step)] = words
    }

    /** A message that did not arrive is back in the box, under what was written there meanwhile. */
    fun unsent(words: String) {
        message = underDraft(message, words)
    }

    /**
     * An answer to a step that waits no more has lost its place: it goes to the message box, where
     * the person sends it or takes it away.
     *
     * @param waiting the step that waits now.
     * @return whether anything moved.
     */
    fun settle(waiting: CodeEntry.Step?): Boolean {
        val now = waiting?.let(::keyOf)
        val left = kept.keys.filter { it.startsWith(answers) && it != now }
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
