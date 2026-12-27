/*
 * The Code page's More sheet, grouped the way the computer's More panel is: a header with
 * the agent's name, "How it works" (the four everyday settings), "Saving your work",
 * "Advanced" and, set apart, Archive. Pure: it sorts what `codePanel` read from the
 * computer into those groups by Sovra's own names, so an older computer that sends the
 * old panel (Helper, Conversation, Git) is grouped the same way. Every row keeps the
 * computer's own control, so a tap presses exactly what it presses there.
 * The words are shared with the computer and the iPhone.
 */
package ai.sovra.remote.protocol

const val MORE_HOW = "How it works"
const val MORE_SAVING = "Saving your work"
const val MORE_ADVANCED = "Advanced"
const val ROW_WHO = "Who does the coding"
const val ROW_MODEL = "Model"
const val ROW_THINKS = "How much it thinks"
const val ROW_ASKS = "How much it asks"
const val ROW_STYLE = "Helper style"
const val ROW_LANGUAGE = "Language for new code"
const val SAVE_CHECKPOINT = "Save a checkpoint…"
const val SAVE_CHECKPOINT_SUBMIT = "Save checkpoint"
const val CHECKPOINT_INPUT = "What changed, in a few words"
const val TRY_SEPARATELY = "Try an idea on a new branch…"
const val START_THIS_TRY = "Start this try"
const val TRY_NAME_INPUT = "Name for this try"
const val CHANGE_BRANCH = "Change branch…"
/** The Code model's default, as the computer now says it (an older one says `Use the chat model`). */
const val SAME_AS_CHAT = "Same as chat"
const val CHECK_AGAIN = "Check again: refresh what is saved and the branch"
const val ARCHIVE_SESSION = "Archive this session"
private const val LEGACY_ARCHIVE = "Archive this agent"
const val MORE_ARCHIVE = "Put this session away"
const val ARCHIVE_KEEPS = "It leaves the list of sessions. Its conversation and its work are kept, and it stays under Archived."
const val STYLE_MEANING = "A ready-made way of working the helper offers, such as Build (makes changes) or Plan (only plans)."
/** Under Advanced while it is closed, so nothing seems missing. */
const val ADVANCED_HINT = "Helper style, language, instructions, show thinking, copy draft and branches."

/** What the sheet says itself, so the computer's copy of it is not shown twice. */
private val SAID_BY_SHEET = setOf(
    STYLE_MEANING, ADVANCED_HINT, ARCHIVE_KEEPS, MORE_ARCHIVE,
    "Put this agent away", "It leaves the list of agents. Its conversation and its work are kept, and it stays under Archived.",
)

/** The computer's older names for the same rows: the phone shows the shared words. */
private val SETTING_WORDS = mapOf(
    SETTING_MODEL to ROW_MODEL,
    "How much the helper thinks" to ROW_THINKS,
    "How much the helper asks" to ROW_ASKS,
    "Agent" to ROW_STYLE,
)

/** Settings that belong under Advanced, in the shared words. */
private val ADVANCED_SETTINGS = setOf(ROW_STYLE, ROW_LANGUAGE)

/** An older computer's Git words for the same buttons, and the group each belongs to. */
private val BUTTON_WORDS = mapOf(
    "Try something separately…" to (TRY_SEPARATELY to MoreGroup.Saving),
    "Commit…" to (SAVE_CHECKPOINT to MoreGroup.Saving),
    "Branch…" to (CHANGE_BRANCH to MoreGroup.Advanced),
    "Refresh git status" to (CHECK_AGAIN to MoreGroup.Advanced),
)

/** The branch's own buttons under Advanced: the branch name is said right above them. */
private val BRANCH_BUTTONS = setOf(CHANGE_BRANCH, "New worktree…", "Remove its own copy…", CHECK_AGAIN)

/** An older computer's line after a commit, `Committed 1a2b3c4`, in the shared words. */
private val COMMITTED = Regex("""^Committed (\S+)$""")
private fun savedWords(text: String) = COMMITTED.matchEntire(text)?.let { "Checkpoint saved (${it.groupValues[1]})" } ?: text

/** The computer's section titles, old and new, and the group each belongs to. */
private val SECTION_TITLES = mapOf(
    "Helper" to MoreGroup.How,
    MORE_HOW to MoreGroup.How,
    "Git" to MoreGroup.Saving,
    MORE_SAVING to MoreGroup.Saving,
    "Conversation" to MoreGroup.Advanced,
    MORE_ADVANCED to MoreGroup.Advanced,
)

/** Buttons that always sit under Advanced, wherever the computer draws them. */
private fun advancedButton(label: String) =
    label.startsWith("Terminal: ") || label.startsWith("Review changes: ") || label.startsWith("Instructions") ||
        label == "Show thinking" || label == "Hide thinking" || label == "Copy draft" || label == "New worktree…" ||
        label == "Remove its own copy…" || label == CHANGE_BRANCH ||
        label.startsWith("Check again") || label == "Create worktree" || label == "New worktree branch name"

/** Git's line about what changed: `No changes`, `1 changed`, `3+ changed`, or the newer plain words (and the wait before git answers). */
private val CHANGED = Regex("""^(No changes|Checking whether your work is saved…|\d+\+? changed|All saved|\d+ files? changed since the last save|More than \d+ files changed since the last save)(\. (Show|Hide) which)?$""")

/** The status line without the button's own words for opening the list of files. */
private fun statusWords(label: String) = label.removeSuffix(". Show which").removeSuffix(". Hide which")

private fun looksLikePath(text: String) =
    text.startsWith("/") || text.startsWith("~") || Regex("""^[A-Za-z]:\\""").containsMatchIn(text)

enum class MoreGroup { How, Saving, Advanced }

/** One row of the sheet. */
sealed interface MoreItem {
    val key: String

    /**
     * A labelled setting with what it is set to. [element] is the computer's own picker;
     * none when an older computer only says it (How much it asks).
     */
    data class Setting(
        override val key: String,
        val name: String,
        val value: String?,
        val element: UiElement?,
        /** When a choice takes hold, or why it cannot change now. Shown under the row. */
        val caption: String? = null,
        /** The Code model: a list of names to tap, not a picker to type into. */
        val model: Boolean = false,
        /** How much it asks: the same choices as the mode button under the message box. */
        val asks: Boolean = false,
    ) : MoreItem

    data class Button(val element: UiElement, val label: String) : MoreItem { override val key get() = element.target }
    data class Toggle(val element: UiElement, val on: Boolean) : MoreItem { override val key get() = element.target }
    /** A text box on the computer; the phone types into it. */
    data class Field(
        val element: UiElement,
        /** The button the computer shows right after the box (Save checkpoint, Start this try): typing ends by pressing it. */
        val submit: Button? = null,
    ) : MoreItem { override val key get() = element.target }
    data class Note(override val key: String, val text: String) : MoreItem
}

data class CodeMore(
    /** The agent's name, when the computer says it in the panel. */
    val name: String?,
    /** Where the agent works, including any goal, branch and worktree sent by the computer. */
    val folder: String?,
    val rename: UiElement?,
    /** The name box and its Save name and Cancel, while renaming on the computer. */
    val renaming: List<MoreItem>,
    val how: List<MoreItem>,
    /** One line: what has changed since the last save. */
    val savingStatus: String?,
    /** Pressing the status line shows the changed files on the computer. */
    val savingFiles: UiElement?,
    val saving: List<MoreItem>,
    val advanced: List<MoreItem>,
    /** The computer's own Advanced disclosure, when it folds Advanced itself. */
    val advancedToggle: UiElement?,
    val archive: UiElement?,
    /** The active/paused/met goal card and its controls, when present. */
    val goal: CodeGoal? = null,
    /** Services listed in the project's `opencode.json`, when present. */
    val services: CodeServices? = null,
    /** Board target and address picker (`Where this project runs`), when present. */
    val whereRuns: CodeWhereRuns? = null,
)

/**
 * Sort the More panel into the sheet's groups. [frame] is `More for this project`;
 * [mode] is how much the helper asks as the message box's button says it, used when the
 * computer does not name it in More.
 */
fun codeMore(snapshot: InspectResult, frame: UiElement, mode: String? = codeScreen(snapshot)?.composer?.mode): CodeMore {
    val page = codePanel(snapshot, frame, MORE_TITLE)
    val inFrame = snapshot.elements.filter { it !== frame && contains(frame, it) && !it.label.isNullOrBlank() && it.bounds.height > 0 }
    // The computer's own section titles, old and new, top to bottom. The settings reader
    // leaves words out, so they are read here, and each control belongs to the section
    // drawn above it.
    val sections = inFrame.filter {
        (it.role == "Heading" && (it.named() in SECTION_TITLES || it.named() in SAID_BY_SHEET)) || (it.role == "Button" && it.named() == MORE_ADVANCED)
    }
        .sortedBy { it.bounds.y }
    val byTarget = snapshot.elements.associateBy { it.target }
    fun sectionOf(target: String): MoreGroup? {
        val y = byTarget[target]?.bounds?.y ?: return null
        val above = sections.lastOrNull { it.bounds.y <= y } ?: return null
        return SECTION_TITLES[above.named()]
    }

    var rename: UiElement? = null
    var archive: UiElement? = null
    var advancedToggle: UiElement? = null
    var savingFiles: UiElement? = null
    var savingStatus: String? = null
    val renaming = mutableListOf<MoreItem>()
    val groups = MoreGroup.entries.associateWith { mutableListOf<MoreItem>() }
    fun add(to: MoreGroup, item: MoreItem) { groups.getValue(to) += item }
    fun setting(element: UiElement): MoreItem.Setting? {
        val read = codeSetting(element) ?: return null
        val shown = SETTING_WORDS[read.name] ?: read.name
        val value = if (read.name == SETTING_MODEL && read.value == CHAT_MODEL) SAME_AS_CHAT else read.value
        return MoreItem.Setting(
            element.target, shown, value, element, read.caption,
            model = read.name == SETTING_MODEL, asks = shown == ROW_ASKS,
        )
    }
    fun placeSetting(item: MoreItem.Setting) =
        add(if (item.name in ADVANCED_SETTINGS || sectionOf(item.key) == MoreGroup.Advanced) MoreGroup.Advanced else MoreGroup.How, item)

    // Sovra's window ends where the Code page does: a button drawn below it (the window's
    // own corner) is not part of More, though More's frame reaches past it.
    val window = codeScreen(snapshot)?.root?.bounds?.let { it.y + it.height }
    fun outside(element: UiElement) = window != null && element.visible && element.bounds.y >= window

    // Nested feature groups inside More (Goal, Services, Where this project runs) are parsed
    // into their own typed fields below; skip their inner items here so they don't duplicate
    // into flat Saving/How/Advanced lists.
    val nestedGroupNames = setOf("Goal", SERVICES_GROUP, "Where this project runs")
    val nestedFrames = inFrame.filter { it.role == "Group" && it.label in nestedGroupNames }
    fun insideNestedGroup(target: String): Boolean {
        val element = byTarget[target] ?: return false
        return nestedFrames.any { frameEl -> element !== frameEl && contains(frameEl, element) }
    }

    val captions = mutableSetOf<String>()
    for (item in page.items) {
        if (item is PageItem.Action && outside(item.element)) continue
        if (item !is PageItem.Break && insideNestedGroup(item.key)) continue
        when (item) {
            is PageItem.Break -> Unit
            // A warning on the Code page reads like any other note under its section.
            is PageItem.Alert -> if (item.text !in captions && item.text !in SAID_BY_SHEET && item.text !in SECTION_TITLES) {
                add(sectionOf(item.key) ?: MoreGroup.How, MoreItem.Note(item.key, savedWords(item.text)))
            }
            // The Code page has no sliders; one from a newer computer still presses through.
            is PageItem.Slider -> add(sectionOf(item.key) ?: MoreGroup.Advanced, MoreItem.Button(item.element, item.element.named()))
            is PageItem.Heading -> if (item.text !in SECTION_TITLES && item.text !in SAID_BY_SHEET) {
                add(sectionOf(item.key) ?: MoreGroup.Advanced, MoreItem.Note(item.key, item.text))
            }
            is PageItem.Text -> {
                val text = item.text
                when {
                    text in captions || text in SAID_BY_SHEET || text in SECTION_TITLES -> Unit
                    // The status line is said once, at the top of Saving your work.
                    CHANGED.matches(text) -> if (savingStatus == null) savingStatus = text
                    // What Sovra says under a setting stays under that setting's row: the
                    // nearest one above it that has nothing said yet.
                    heldNote(text) && captionUnder(groups.values, byTarget[item.key], text) -> captions += text
                    else -> add(sectionOf(item.key) ?: MoreGroup.How, MoreItem.Note(item.key, savedWords(text)))
                }
            }
            is PageItem.Picker -> setting(item.element)?.let {
                placeSetting(it)
                it.caption?.let { caption -> captions += caption }
            }
            is PageItem.Action -> {
                val element = item.element
                val label = element.named()
                val read = if (element.role == "ComboBox") setting(element) else null
                when {
                    read != null -> placeSetting(read)
                    element.role == "Button" && element.checked != null && advancedButton(label) -> add(MoreGroup.Advanced, MoreItem.Toggle(element, element.checked))
                    label == "Rename" -> rename = element
                    label == "Save name" || (label == "Cancel" && renaming.isNotEmpty()) -> renaming += MoreItem.Button(element, label)
                    label == "Archive" || label == ARCHIVE_SESSION || label == LEGACY_ARCHIVE -> archive = element
                    // Choosing in the Model row opens the same list.
                    label == CHANGE_CODE_MODEL -> Unit
                    label == MORE_ADVANCED -> advancedToggle = element
                    CHANGED.matches(label) && savingStatus == null -> {
                        savingStatus = statusWords(label)
                        savingFiles = element.takeIf { it.disabled != true }
                    }
                    label in BUTTON_WORDS -> BUTTON_WORDS.getValue(label).let { (words, group) -> add(group, MoreItem.Button(element, words)) }
                    label == SAVE_CHECKPOINT || label == TRY_SEPARATELY || label == SAVE_CHECKPOINT_SUBMIT || label == START_THIS_TRY ->
                        add(MoreGroup.Saving, MoreItem.Button(element, label))
                    advancedButton(label) -> add(MoreGroup.Advanced, MoreItem.Button(element, label))
                    label.startsWith("Set up ") || label.startsWith("Stop ") || label.startsWith("Install ") -> add(MoreGroup.How, MoreItem.Button(element, label))
                    else -> add(sectionOf(element.target) ?: MoreGroup.How, MoreItem.Button(element, label))
                }
            }
            is PageItem.Toggle -> {
                val label = item.element.named()
                add(if (advancedButton(label)) MoreGroup.Advanced else sectionOf(item.key) ?: MoreGroup.How, MoreItem.Toggle(item.element, item.on))
            }
            is PageItem.Choice -> add(sectionOf(item.key) ?: MoreGroup.How, MoreItem.Button(item.element, item.element.named()))
            is PageItem.Field -> {
                val label = item.element.named()
                when {
                    label == "Session name" -> renaming.add(0, MoreItem.Field(item.element))
                    label == CHECKPOINT_INPUT || label == TRY_NAME_INPUT -> add(MoreGroup.Saving, MoreItem.Field(item.element))
                    advancedButton(label) -> add(MoreGroup.Advanced, MoreItem.Field(item.element))
                    else -> add(sectionOf(item.key) ?: MoreGroup.How, MoreItem.Field(item.element))
                }
            }
        }
    }

    // A box and the button right after it are one step: type, then press.
    for (list in groups.values) {
        var index = 0
        while (index < list.size - 1) {
            val field = list[index] as? MoreItem.Field
            val next = list[index + 1] as? MoreItem.Button
            if (field != null && next != null && field.submit == null && next.label != SAVE_CHECKPOINT && next.label != TRY_SEPARATELY) {
                list[index] = field.copy(submit = next)
                list.removeAt(index + 1)
            }
            index += 1
        }
    }

    // The words at the top, above every section and setting: the name, then the folder.
    val firstControl = page.items.mapNotNull { item ->
        val element = (item as? PageItem.Action)?.element ?: (item as? PageItem.Picker)?.element ?: return@mapNotNull null
        element.takeIf { it.role == "ComboBox" }?.bounds?.y
    }.minOrNull()
    val top = listOfNotNull(sections.firstOrNull()?.bounds?.y, firstControl).minOrNull() ?: Double.MAX_VALUE
    val words = inFrame.filter {
        (it.role == null || it.role == "Heading") && it.bounds.y < top && it.named() !in SAID_BY_SHEET && it.named() !in SECTION_TITLES &&
            !heldNote(it.named()) && !CHANGED.matches(it.named())
    }.sortedBy { it.bounds.y }.map { it.named() }
    // Newer computers send a single Note above the first setting. Keep every line
    // together so a linked worktree and its nested working folder stay distinguishable.
    val location = inFrame.singleOrNull {
        it.role == "Note" && it.bounds.y < top && !heldNote(it.named()) &&
            (it.named().substringBefore(" · ").substringBefore('\n') in setOf("Project folder", "Project", "Own copy", "Worktree") ||
                looksLikePath(it.named()))
    }
    val folder = location?.named() ?: words.firstOrNull(::looksLikePath) ?: words.drop(1).firstOrNull()
    val name = words.firstOrNull { it != folder }

    // The status line can be words rather than a button.
    if (savingStatus == null) savingStatus = inFrame.firstOrNull { it.role != "Button" && CHANGED.matches(it.named()) }?.named()
    // The branch is said as a status, which the settings reader leaves to the conversation.
    // It sits directly above the branch's own buttons.
    val advanced = groups.getValue(MoreGroup.Advanced)
    val branchLines = inFrame.filter { it.role == "Status" && it.named().startsWith("Branch ") }.map { it.named() } +
        advanced.filterIsInstance<MoreItem.Note>().filter { it.text.startsWith("Branch ") }.map { it.text }
    val branchNotes = branchLines.distinct().map { line ->
        advanced.filterIsInstance<MoreItem.Note>().firstOrNull { it.text == line } ?: MoreItem.Note(inFrame.first { it.named() == line }.target, line)
    }
    advanced.removeAll { it in branchNotes }
    val firstBranchButton = advanced.indexOfFirst { it is MoreItem.Button && it.label in BRANCH_BUTTONS }
    advanced.addAll(if (firstBranchButton >= 0) firstBranchButton else advanced.size, branchNotes)

    // What the computer says after saving (`Checkpoint saved (1a2b3c4)`), a git problem, or that
    // the folder keeps no checkpoints: said as a status, alert or note, which the settings
    // reader also leaves to the conversation.
    val saving = groups.getValue(MoreGroup.Saving)
    inFrame.filter { it.role == "Status" || it.role == "Alert" || it.role == "Note" }
        .filter { sectionOf(it.target) == MoreGroup.Saving && !CHANGED.matches(it.named()) && !heldNote(it.named()) && !it.named().startsWith("Branch ") }
        .sortedBy { it.bounds.y }
        .map { MoreItem.Note(it.target, savedWords(it.named())) }
        .filter { said -> saving.none { it is MoreItem.Note && it.text == said.text } }
        .forEach { saving += it }

    // An older computer says how much it asks as words, or only on the button under the
    // message box: the row is still there, and its choices are that button's.
    val how = groups.getValue(MoreGroup.How)
    if (how.none { it is MoreItem.Setting && it.asks }) {
        val said = inFrame.firstOrNull { it.role == "Note" && it.named().startsWith("$ROW_ASKS: ") }?.named()?.removePrefix("$ROW_ASKS: ")?.trim()
        val value = said ?: mode
        if (value != null) {
            val after = how.indexOfLast { it is MoreItem.Setting }
            how.add(after + 1, MoreItem.Setting("more-asks", ROW_ASKS, value, null, asks = true))
        }
    }
    val screen = codeScreen(snapshot)
    val nestedGoal = inFrame.firstOrNull { it.role == "Group" && it.label == "Goal" }?.let { codeGoal(it, snapshot.elements) }
    val nestedServices = inFrame.firstOrNull { it.role == "Group" && it.label == SERVICES_GROUP }?.let { codeServices(it, snapshot.elements) }
    val nestedWhereRuns = inFrame.firstOrNull { it.role == "Group" && it.label == "Where this project runs" }?.let { codeWhereRuns(it, snapshot.elements) }
    return CodeMore(
        name = name, folder = folder, rename = rename, renaming = renaming,
        how = how, savingStatus = savingStatus, savingFiles = savingFiles,
        saving = saving, advanced = advanced,
        advancedToggle = advancedToggle, archive = archive,
        goal = nestedGoal ?: screen?.goalCard,
        services = nestedServices ?: screen?.services,
        whereRuns = nestedWhereRuns ?: screen?.whereRuns,
    )
}

private fun UiElement.named() = label?.trim().orEmpty()

private const val MORE_TITLE = "More"

/** Put [text] under the setting drawn nearest above [said]. False when there is none to hold it. */
private fun captionUnder(groups: Collection<MutableList<MoreItem>>, said: UiElement?, text: String): Boolean {
    val at = said?.bounds?.y ?: Double.MAX_VALUE
    var best: Pair<MutableList<MoreItem>, Int>? = null
    var bestY = Double.NEGATIVE_INFINITY
    for (list in groups) list.forEachIndexed { index, item ->
        val y = (item as? MoreItem.Setting)?.takeIf { it.caption == null }?.element?.bounds?.y ?: return@forEachIndexed
        if (y <= at && y > bestY) {
            bestY = y
            best = list to index
        }
    }
    val (list, index) = best ?: return false
    list[index] = (list[index] as MoreItem.Setting).copy(caption = text)
    return true
}
