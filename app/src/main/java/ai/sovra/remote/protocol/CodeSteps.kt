/*
 * How the Code conversation is put into plain words: finished steps in a row become one line
 * ("Read 4 files"), a step says what it does without the tool's language, and the end of a turn
 * becomes one answer ("Finished. 2 files changed"). Pure. The iPhone app has the same rules in
 * `CodeSteps.swift`, and both answer the same cases, in `fixtures/code-steps.json`: change them
 * together.
 */
package ai.sovra.remote.protocol

/** One line of the conversation: a thing as it is, or finished steps folded into a sentence. */
sealed interface CodeLine {
    data class One(val entry: CodeEntry) : CodeLine

    /**
     * @property name what the page knows it by: its first step, and how many folds before it begin with the same one.
     * The computer's own names change with every connection, and an open fold is to stay open.
     */
    data class Folded(val steps: List<CodeEntry.Step>, val says: String, val name: String) : CodeLine
}

/** How the last turn ended, when it changed files and nothing went wrong. */
data class CodeFinish(
    /** The computer's own ending line, which this takes the place of. */
    val note: CodeEntry.Note,
    val title: String,
    val says: String,
    /** `10` and `3`, when the computer counted the lines. */
    val added: String?,
    val removed: String?,
    /** For a screen reader, without signs. */
    val spoken: String,
) {
    val lines get() = if (added != null && removed != null) "+$added −$removed" else null
}

/** Where helpers keep their own notes and instructions. Reading them is not work on the project. */
private val HELPER_HOMES = listOf("/.grok/", "/.claude/", "/.codex/", "/.gemini/", "/.config/opencode/", "/.agents/skills/")
private val GETTING_READY = listOf("search memory", "search tools", "search_knowledge", "load the ", "update todos")
private const val READY = "Getting ready"
private const val WAITING_FOR_YOU = "Waiting for you"
private const val NOW = "Now: "
private const val PROJECT_FOLDER = "the project folder"
private val FILES_OF_A_KIND = Regex("""\*\.([A-Za-z0-9]+)""")
private val TURN_CHANGED = Regex("""^Changed (\d+) files?(?: · \+(\d+) [−-](\d+))?$""")

private enum class StepKind { Changed, Ran, Read, Looked, Other, Ready }

/** The conversation's entries, with finished steps in a row folded into one line. */
fun codeLines(entries: List<CodeEntry>): List<CodeLine> {
    val lines = mutableListOf<CodeLine>()
    val row = mutableListOf<CodeEntry.Step>()
    fun close() {
        if (row.size > 1) {
            val first = row.first().what
            lines += CodeLine.Folded(row.toList(), foldedWords(row), "$first|${lines.count { it is CodeLine.Folded && it.steps.first().what == first }}")
        } else row.mapTo(lines) { CodeLine.One(it) }
        row.clear()
    }
    for (entry in entries) {
        // An answered question stays in sight: it holds what the person decided.
        if (entry is CodeEntry.Step && entry.state == "Done" && !entry.what.startsWith("Ask: ")) row += entry
        else {
            close()
            lines += CodeLine.One(entry)
        }
    }
    close()
    return lines
}

private fun foldedWords(steps: List<CodeEntry.Step>): String {
    val paths = steps.groupBy({ stepKind(it.what) }, { stepPath(it.what) })
    fun files(kind: StepKind, verb: String) = paths[kind]?.distinct()?.let { if (it.size == 1) "$verb ${fileName(it.first())}" else "$verb ${it.size} files" }
    val parts = listOfNotNull(
        files(StepKind.Changed, "changed"),
        paths[StepKind.Ran]?.let { "ran ${counted(it.size, "command")}" },
        files(StepKind.Read, "read"),
        if (StepKind.Looked in paths) "looked around the project" else null,
        paths[StepKind.Other]?.let { "did ${counted(it.size, "other step")}" },
    )
    return when {
        parts.isEmpty() -> READY
        parts.size > 2 -> "${steps.size} steps, all done"
        else -> parts.joinToString(" and ").replaceFirstChar(Char::uppercaseChar)
    }
}

/**
 * What a step does, in plain words. Only for steps that run or are done: while one waits, was
 * declined or failed, the computer's exact words are what the person has to judge.
 */
fun stepWords(what: String, state: String): String {
    val done = state == "Done"
    if (!done && state != "Running" && state != "Running in background") return firstLine(what)
    if (isGettingReady(what)) return READY
    val step = withoutHelper(what)
    fun say(finished: String, now: String) = if (done) finished else now
    fun after(prefix: String) = step.removePrefix(prefix)
    return when {
        step.startsWith("Read ") -> say("Read ", "Reading ") + fileName(after("Read "))
        step.startsWith("List ") -> say("Looked at ", "Looking at ") + after("List ").let {
            if (it == PROJECT_FOLDER || it == ".") "the project’s files" else "the files in ${fileName(it)}"
        }
        step.startsWith("Find ") -> say("Searched for ", "Searching for ") + filesLike(after("Find "))
        searchesFiles(step) -> {
            val place = after("Search ").substringBefore(" for ")
            say("Searched ", "Searching ") + (if (place == PROJECT_FOLDER) "the project" else fileName(place)) + " for “${step.substringAfter(" for ")}”"
        }
        step.startsWith("Edit ") -> say("Changed ", "Changing ") + fileName(after("Edit "))
        step.startsWith("Write ") -> say("Wrote ", "Writing ") + fileName(after("Write "))
        step.startsWith("Run in the background ") -> say("Started ", "Running ") + firstLine(after("Run in the background "))
        step.startsWith("Run: ") -> say("Ran ", "Running ") + firstLine(after("Run: "))
        step.startsWith("Run ") -> say("Ran ", "Running ") + firstLine(after("Run "))
        else -> firstLine(step)
    }
}

/** What stands beside a step. A question or a step that waits is the person's turn, whatever else the computer calls it. */
fun stepState(state: String, waits: Boolean) = if (waits) WAITING_FOR_YOU else state

/** What the helper does now, in the same words as the step that does it. What is no step stays as the computer says it. */
fun workingWords(headline: String) =
    if (headline.startsWith(NOW)) stepWords(headline.removePrefix(NOW), "Running") else headline

/** What a waiting step wants, from what the step itself says. Never guessed: what it does not say is "do this". */
fun waitingTitle(step: CodeEntry.Step): String {
    val kind = stepKind(step.what)
    if (kind == StepKind.Ran) return "It wants to run a command"
    val files = step.changes.map { it.path }.distinct().ifEmpty { if (kind == StepKind.Changed) listOf(stepPath(step.what)) else emptyList() }
    return when (files.size) {
        0 -> "It wants to do this"
        1 -> "It wants to change ${fileName(files.first())}"
        else -> "It wants to change ${files.size} files"
    }
}

/**
 * The card that ends a turn. Null while it works or waits, when something went wrong and when
 * no file changed: a plain answer needs no card.
 */
fun codeFinish(entries: List<CodeEntry>, plan: List<PlanItem>, working: Boolean, waiting: Boolean): CodeFinish? {
    if (working || waiting) return null
    val notes = entries.drop(entries.indexOfLast { it is CodeEntry.Request } + 1).filterIsInstance<CodeEntry.Note>()
    if (notes.any { it.problem }) return null
    val note = notes.lastOrNull { TURN_CHANGED.matches(it.text) } ?: return null
    val (files, added, removed) = TURN_CHANGED.matchEntire(note.text)!!.destructured
    val count = files.toIntOrNull() ?: return null
    if (count == 0) return null
    val title = when {
        notes.any { it.text.startsWith("Stopped") } -> "Stopped"
        plan.any { it.state == "To do" || it.doing } -> "Finished for now"
        else -> "Finished"
    }
    val says = "${counted(count, "file")} changed"
    val lines = if (added.isEmpty()) "" else ", ${added.toIntOrNull()?.let { counted(it, "line") } ?: "$added lines"} added, $removed taken out"
    return CodeFinish(note, title, says, added.ifEmpty { null }, removed.ifEmpty { null }, "$title. $says$lines")
}

/** Before which line the plan stands: the finish card ends a turn, so nothing comes after it. Otherwise it is the last. */
fun planPlace(lines: List<CodeLine>, finish: CodeFinish?): Int =
    lines.indexOfFirst { it is CodeLine.One && finish != null && it.entry == finish.note }.takeIf { it >= 0 } ?: lines.size

/** The plan in one line. */
fun planWords(plan: List<PlanItem>) = "Plan: ${plan.count { it.done }} of ${plan.size} done"

/** `Step 3 of 4: Make it fit phones`, while one part of the plan is being done. */
fun planStepNow(plan: List<PlanItem>): String? {
    val now = plan.indexOfFirst { it.doing }
    return if (now < 0) null else "Step ${now + 1} of ${plan.size}: ${plan[now].text}"
}

private fun counted(count: Int, one: String) = "$count $one${if (count == 1) "" else "s"}"

private fun firstLine(text: String) = text.trim().lineSequence().first().trim()

private fun fileName(path: String): String = path.trim().trimEnd('/').let { it.substringAfterLast('/').ifEmpty { it } }

/** A sub-helper's step carries its name first: `Explore · Read a.txt`. */
private fun withoutHelper(what: String): String {
    val step = what.trim()
    val helper = step.substringBefore(" · ", "")
    return if (helper.isEmpty() || ' ' in helper) step else step.substringAfter(" · ")
}

private fun isGettingReady(what: String): Boolean {
    val step = withoutHelper(what)
    return GETTING_READY.any { step.lowercase().startsWith(it) } || step.startsWith("Read ") && isHelpersOwn(step.removePrefix("Read ").trim())
}

private fun isHelpersOwn(path: String) =
    HELPER_HOMES.any { it in path } || path.startsWith("~") && "/." in path || path.endsWith("/SKILL.md") || path == "SKILL.md"

/** `Search src for opening hours`, and not a search of the web. */
private fun searchesFiles(step: String) =
    step.startsWith("Search ") && " for " in step.removePrefix("Search ") && !step.startsWith("Search the web")

private fun filesLike(pattern: String): String {
    val kind = FILES_OF_A_KIND.matchEntire(pattern.substringAfterLast('/'))?.groupValues?.get(1)
    return if (kind != null) "${kind.uppercase()} files" else "files named $pattern"
}

private fun stepKind(what: String): StepKind {
    val step = withoutHelper(what)
    return when {
        isGettingReady(what) -> StepKind.Ready
        step.startsWith("Edit ") || step.startsWith("Write ") -> StepKind.Changed
        step.startsWith("Read ") -> StepKind.Read
        step.startsWith("Run ") || step.startsWith("Run: ") -> StepKind.Ran
        step.startsWith("List ") || step.startsWith("Find ") || searchesFiles(step) -> StepKind.Looked
        else -> StepKind.Other
    }
}

/** The file a step reads or changes. */
private fun stepPath(what: String) = withoutHelper(what).substringAfter(' ').trim()
