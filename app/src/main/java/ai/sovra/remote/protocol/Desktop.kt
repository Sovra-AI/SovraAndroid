/*
 * Reads Sovra's own screens out of an Inspect snapshot so the phone can show them
 * natively: controls, the conversation, the chat list and the sidebar pages. Pure and
 * label-based; never parses target IDs. Roles are AccessKit `Role` names as the desktop
 * prints them (`Button`, `TextInput`…); messages are `Comment` (you) and `Article` (Sovra).
 */
package ai.sovra.remote.protocol

private val TEXT_ROLES = setOf("TextInput", "MultilineTextInput", "SearchInput", "EmailInput", "NumberInput", "PasswordInput", "ComboBox")
private val ACTION_ROLES = setOf(
    "Button", "DefaultButton", "Link", "CheckBox", "Switch", "RadioButton", "Tab", "MenuItem", "MenuItemCheckBox",
    "MenuItemRadio", "ListItem", "ListBoxOption", "TreeItem", "DisclosureTriangle", "ToggleButton", "PopupButton", "Slider", "ComboBox",
)
private val SCROLL_ROLES = setOf("ScrollView", "List", "ListBox", "Tree", "Grid", "Table", "Log", "Feed", "Document")

enum class ElementKind { Text, Action, Scroll, Content }

val UiElement.kind: ElementKind
    get() = when (role) {
        in TEXT_ROLES -> ElementKind.Text
        in ACTION_ROLES -> ElementKind.Action
        in SCROLL_ROLES -> ElementKind.Scroll
        else -> ElementKind.Content
    }

/** A readable name; elements with no label fall back to their role. */
fun UiElement.describe(): String =
    label?.trim()?.takeIf { it.isNotEmpty() } ?: role?.replace(Regex("([a-z])([A-Z])"), "$1 $2")?.lowercase() ?: "Unnamed control"

private val byReadingOrder = compareBy<UiElement>({ it.bounds.y }, { it.bounds.x })

private fun InspectResult.visible() = elements.filter { it.visible }

private fun overlaps(a: UiElement, b: UiElement): Boolean {
    val p = a.bounds
    val q = b.bounds
    return p.x < q.x + q.width && q.x < p.x + p.width && p.y < q.y + q.height && q.y < p.y + p.height
}

internal fun contains(outer: UiElement, inner: UiElement): Boolean {
    val a = outer.bounds
    val b = inner.bounds
    return b.x >= a.x && b.y >= a.y && b.x + b.width <= a.x + a.width && b.y + b.height <= a.y + a.height
}

/** Visible, labelled controls in reading order. */
fun actionableControls(snapshot: InspectResult): List<UiElement> = snapshot.elements
    .filter { it.visible && it.kind != ElementKind.Content && (!it.label.isNullOrBlank() || it.kind == ElementKind.Text) }
    .sortedWith(byReadingOrder)

/** Visible text that is not itself a control; with `within`, only text inside that element. */
fun readableText(snapshot: InspectResult, within: UiElement? = null): List<UiElement> = snapshot.elements
    .filter { it.visible && it.kind == ElementKind.Content && !it.label.isNullOrBlank() && (within == null || contains(within, it)) }
    .sortedWith(byReadingOrder)

internal val InspectResult.inProjectChat: Boolean
    get() = activeTab == "Projects" && chatProject != null && chatSession != null

/** Sovra's chat transcript: the visible `Log` region (labelled "Conversation"). */
fun conversationArea(snapshot: InspectResult): UiElement? {
    if (snapshot.activeTab != null && snapshot.activeTab != "Chat" && !snapshot.inProjectChat) return null
    val logs = snapshot.elements.filter { it.visible && it.role == "Log" && it.bounds.width > 0 && it.bounds.height > 0 }
    return logs.firstOrNull { it.label?.trim()?.lowercase() == "conversation" } ?: logs.firstOrNull()
}

private val COMPOSER_HINT = Regex("(message|ask|prompt|reply)", RegexOption.IGNORE_CASE)

// Sidebar search ("Search chats") and filters are text inputs too; typing a message there is wrong.
private val NOT_COMPOSER = Regex("(search|filter|find)", RegexOption.IGNORE_CASE)

/**
 * The chat box. Sovra's composer is a multiline input labelled "Message Sovra"; prefer
 * inputs marked with `composerAction`, then multiline inputs (preferring composer-like
 * labels when the conversation log is present). Any other box is never the chat box, and
 * nothing on the Code page or another sidebar tab is.
 */
fun findComposer(snapshot: InspectResult): UiElement? {
    if (snapshot.activeTab != null && snapshot.activeTab != "Chat" && !snapshot.inProjectChat) return null
    if (showsCode(snapshot)) return null
    if (snapshot.activeTab == null) {
        val otherPageActive = sidebarPages(snapshot, includeHidden = true).any {
            it.label?.trim()?.lowercase() != "chat" && (it.selected == true || it.checked == true)
        }
        if (otherPageActive) return null
    }
    val inputs = snapshot.elements.filter {
        it.visible && it.disabled != true && it.kind == ElementKind.Text && it.role != "SearchInput" &&
            !(it.label != null && NOT_COMPOSER.containsMatchIn(it.label))
    }
    // Project tools also have text fields. Never treat a note or search box as a message.
    if (snapshot.inProjectChat) return inputs.firstOrNull { it.label == "Message Sovra" }
        ?: inputs.singleOrNull { it.role == "MultilineTextInput" }?.takeIf {
            snapshot.elements.any { control -> control.visible && control.composerAction == "send" }
        }
    val withAction = inputs.filter { it.composerAction != null }
    if (withAction.isNotEmpty()) return withAction.maxByOrNull { it.bounds.y }
    val multiline = inputs.filter { it.role == "MultilineTextInput" }
    val hinted = inputs.filter { it.label != null && COMPOSER_HINT.containsMatchIn(it.label) }
    val pool = if (conversationArea(snapshot) != null) {
        multiline.filter { it.label != null && COMPOSER_HINT.containsMatchIn(it.label) }
            .ifEmpty { multiline }
            .ifEmpty { hinted }
    } else {
        multiline.ifEmpty { hinted }
    }
    return pool.maxByOrNull { it.bounds.y }
}

// Whole-label match: Sovra has many "Stop …" buttons ("Stop phone control", "Stop sharing")
// that must never be pressed as "stop work". Composer: "Stop generating" / "إيقاف التوليد".
private val STOP_HINT = Regex("^(stop|stop (generating|response|working)|إيقاف التوليد)$", RegexOption.IGNORE_CASE)

/** The real "stop" control of ongoing work, if one is visible. */
fun findStop(snapshot: InspectResult): UiElement? = snapshot.elements.firstOrNull {
    it.visible && it.disabled != true && it.kind == ElementKind.Action && it.label != null && STOP_HINT.matches(it.label.trim())
}

/** Bounding box of the whole window, used to scale the picture of it. */
fun windowSize(snapshot: InspectResult): Pair<Double, Double> {
    var width = 0.0
    var height = 0.0
    for (element in snapshot.elements) {
        if (!element.visible) continue
        width = maxOf(width, element.bounds.x + element.bounds.width)
        height = maxOf(height, element.bounds.y + element.bounds.height)
    }
    return maxOf(width, 1.0) to maxOf(height, 1.0)
}

data class Message(
    val id: String,
    val fromYou: Boolean,
    val text: String,
    val attachments: List<ChatAttachment> = emptyList(),
    val activityCards: List<ActivityCard> = emptyList(),
    val speaker: ChatSpeaker? = null,
    val places: List<ChatPlace> = emptyList(),
    val mediaItems: List<ChatMediaItem> = emptyList(),
    /** Plans for a workflow that Sovra's helper made in this reply; null for every other message. */
    val plans: Rows<WorkflowPlan>? = null,
)

data class Transcript(
    val messages: List<Message>,
    /** The conversation continues above what the computer is showing. */
    val earlier: Boolean,
    /** Sovra's own status line while it works ("Sovra is writing"), if shown. */
    val working: String?,
)

fun transcript(snapshot: InspectResult): Transcript {
    val area = conversationArea(snapshot)
    // Overlap, not containment: a long reply can be partly scrolled out of the conversation.
    val shown = snapshot.visible().filter { area == null || overlaps(area, it) }
    val bubbles = shown.filter { (it.role == "Comment" || it.role == "Article") && (!it.label.isNullOrBlank() || it.attachments.isNotEmpty() || it.activityCards.isNotEmpty() || it.places.isNotEmpty() || it.mediaItems.isNotEmpty()) }.sortedWith(byReadingOrder)
    val earlier = area != null && bubbles.isNotEmpty() && bubbles[0].bounds.y < area.bounds.y - 1
    val status = shown.firstOrNull { it.role == "Status" && !it.label.isNullOrBlank() }
    val messages = bubbles.map {
        Message(it.messageId ?: it.target, it.role == "Comment", it.label.orEmpty().trim(), it.attachments, it.activityCards, it.speaker, it.places, it.mediaItems)
    }
    val dock = snapshot.liveTeam?.takeUnless { team -> messages.any { it.id == team.id } }
    return Transcript(messages + listOfNotNull(dock), earlier, status?.label?.trim())
}

data class ChatEntry(val title: String, val element: UiElement, /** On screen in Sovra's sidebar. */ val shown: Boolean)

private const val OPEN_CONVERSATION = "Open conversation "
const val CHAT_SEARCH_LABEL = "Search chats"
const val NEW_CHAT_LABEL = "Start a fresh conversation"

/**
 * The chats Sovra's sidebar has rendered: the ones on screen plus the few it keeps just
 * outside its scrolled list. Older chats appear as the list scrolls, or by searching.
 */
fun chatList(snapshot: InspectResult): List<ChatEntry> = snapshot.elements
    .filter { it.role == "Button" && it.label?.startsWith(OPEN_CONVERSATION) == true }
    .sortedWith(byReadingOrder)
    .distinctBy { it.target }
    .map { ChatEntry(it.label!!.removePrefix(OPEN_CONVERSATION).trim(), it, it.visible) }
    .filter { it.title.isNotEmpty() }

/** A sidebar destination by its exact label ("Chat", "Skills"…). */
fun findNavigation(snapshot: InspectResult, label: String): UiElement? = snapshot.visible()
    .firstOrNull { it.role == "Button" && it.disabled != true && it.label?.trim()?.lowercase() == label.lowercase() }

/** Non-page controls in the sidebar rail/header that must never appear as destination rows. */
private val EXCLUDED_NAV_LABELS = setOf(
    "expand sidebar and chat history",
    "collapse sidebar",
    "start a fresh conversation",
    "new chat",
    "sign out",
    "take a guided tour",
)

private fun isExcludedNav(label: String?): Boolean =
    label?.trim()?.lowercase().let { it.isNullOrEmpty() || it in EXCLUDED_NAV_LABELS }

/** The desktop sidebar's navigation `ScrollView`, when exposed. */
internal fun sidebarScroller(snapshot: InspectResult): UiElement? {
    val match: (UiElement) -> Boolean = {
        it.role == "ScrollView" &&
            it.label?.trim()?.equals("Sidebar navigation", ignoreCase = true) == true &&
            it.bounds.width > 0 && it.bounds.height > 0
    }
    return snapshot.visible().firstOrNull(match) ?: snapshot.elements.firstOrNull(match)
}

/** Finds the `"Chat"` sidebar entry across visible and off-screen elements, preferring `"Sidebar navigation"`. */
private fun findChatReference(snapshot: InspectResult): UiElement? {
    val isChat: (UiElement) -> Boolean = {
        it.role == "Button" && it.disabled != true && it.label?.trim()?.equals("Chat", ignoreCase = true) == true
    }
    val navScroller = sidebarScroller(snapshot)
    if (navScroller != null) {
        snapshot.elements.firstOrNull { isChat(it) && within(navScroller, it) }?.let { return it }
        snapshot.elements.firstOrNull {
            isChat(it) && it.bounds.x >= navScroller.bounds.x - 1.0 &&
                it.bounds.x + it.bounds.width <= navScroller.bounds.x + navScroller.bounds.width + 1.0
        }?.let { return it }
    }
    return findNavigation(snapshot, "Chat") ?: snapshot.elements.firstOrNull(isChat)
}

/**
 * Internal sidebar page reader that can include off-screen (`!visible`) entries for
 * layout boundary and active-tab detection.
 */
internal fun sidebarPages(
    snapshot: InspectResult,
    alignedWith: UiElement? = null,
    includeHidden: Boolean = false,
): List<UiElement> {
    val pool = if (includeHidden) snapshot.elements else snapshot.visible()
    val navScroller = sidebarScroller(snapshot)
    val chat = alignedWith ?: findChatReference(snapshot)
    if (chat == null) {
        if (navScroller == null) return emptyList()
        return pool.filter {
            it.role == "Button" && !isExcludedNav(it.label) &&
                it.bounds.x >= navScroller.bounds.x - 1.0 &&
                it.bounds.x + it.bounds.width <= navScroller.bounds.x + navScroller.bounds.width + 1.0
        }.sortedWith(byReadingOrder)
    }
    fun same(a: Double, b: Double) = kotlin.math.abs(a - b) <= 1
    return pool.filter {
        it.role == "Button" && !isExcludedNav(it.label) &&
            same(it.bounds.x, chat.bounds.x) &&
            same(it.bounds.width, chat.bounds.width) &&
            same(it.bounds.height, chat.bounds.height)
    }.sortedWith(byReadingOrder)
}

/**
 * Sovra's sidebar pages (Chat, Skills, Team, Artifacts, Schedules, Groups, Models, …,
 * Settings): buttons laid out exactly like the "Chat" entry — same column, width and row height.
 */
fun pages(snapshot: InspectResult, alignedWith: UiElement? = null): List<UiElement> =
    sidebarPages(snapshot, alignedWith = alignedWith, includeHidden = false)

/** One option in the phone's **More** directory, merging desktop `nav_tabs` and sidebar buttons. */
data class DirectoryEntry(
    val id: String,
    val label: String,
    val subtitle: String? = null,
    val badge: String? = null,
    val active: Boolean = false,
    val element: UiElement? = null,
)

private fun directorySubtitle(key: String): String? = when (key.trim().lowercase()) {
    "meetings" -> "Take project notes and turn actions into tasks on a board."
    "projects" -> "Organise boards, goals, documents and project chats."
    "code" -> "Work with coding agents, files and diffs."
    "skills" -> "Browse and manage slash commands and tools."
    "plugins" -> "Install extensions and open plugin workspaces."
    "team" -> "Choose which AI teammates join your chats."
    "artifacts" -> "View saved pages, tables, documents and records."
    "records" -> "Browse saved records and history."
    "schedules" -> "Set up recurring tasks and reminders."
    "workflows" -> "Tasks Sovra does the same way every time."
    "groups" -> "Start or join a Sovra group, invite people and share notes."
    "models" -> "Download local models and pick your active AI."
    "training" -> "Review training runs and fine-tuned models."
    // Only an older computer lists this page; its content is now the top of Models.
    "my ai's", "my ais" -> "Configure question sorting, tiers and thinking."
    "knowledge" -> "Find anything Sovra knows about you, your files and people."
    "connections" -> "Connect email, calendars, online AIs and apps."
    "settings" -> "Appearance, language, privacy and desktop options."
    else -> null
}

/**
 * Every option shown in **More**, excluding `"Chat"`. Uses `snapshot.navTabs` when sent
 * by newer desktops (keeping order, localized labels, active flags and live badges), or
 * falls back to `pages(snapshot)` for older desktops.
 */
fun directoryEntries(snapshot: InspectResult): List<DirectoryEntry> {
    val allNav = sidebarPages(snapshot, includeHidden = true)
    fun matchNav(name: String): UiElement? {
        val target = name.trim()
        return allNav.firstOrNull { it.visible && it.label?.trim().equals(target, ignoreCase = true) }
            ?: allNav.firstOrNull { it.label?.trim().equals(target, ignoreCase = true) }
    }
    val tabs = snapshot.navTabs
    if (!tabs.isNullOrEmpty()) {
        return tabs
            .filter { it.id.trim().lowercase() != "chat" }
            .map { tab ->
                DirectoryEntry(
                    id = tab.id,
                    label = tab.label,
                    subtitle = directorySubtitle(tab.id) ?: directorySubtitle(tab.label),
                    badge = tab.badge,
                    active = tab.active || (snapshot.activeTab != null && snapshot.activeTab.equals(tab.id, ignoreCase = true)),
                    element = matchNav(tab.label) ?: matchNav(tab.id),
                )
            }
    }
    return pages(snapshot)
        .filter { it.label?.trim()?.lowercase() != "chat" }
        .map { el ->
            val label = el.label!!.trim()
            DirectoryEntry(
                id = label,
                label = label,
                subtitle = directorySubtitle(label),
                badge = null,
                active = el.selected == true || el.checked == true || (snapshot.activeTab != null && snapshot.activeTab.equals(label, ignoreCase = true)),
                element = el,
            )
        }
}

/** Sovra's window bar (title, "Phone control is on", "Development mode") above every page. */
private const val WINDOW_BAR_HEIGHT = 34.0

/**
 * Controls in the order a person looks for them: the open page first, then Sovra's
 * sidebar and window bar (the page shortcuts are already a row of their own).
 */
fun pageFirst(snapshot: InspectResult, controls: List<UiElement>): List<UiElement> {
    val chat = findNavigation(snapshot, "Chat") ?: return controls
    val sidebarEnd = chat.bounds.x + chat.bounds.width
    val shortcuts = pages(snapshot).map { it.target }.toSet()
    val rest = controls.filter { it.target !in shortcuts }
    val (onPage, elsewhere) = rest.partition { it.bounds.x >= sidebarEnd && it.bounds.y >= WINDOW_BAR_HEIGHT }
    return onPage + elsewhere
}

private val TOGGLE_ROLES = setOf("CheckBox", "Switch", "ToggleButton", "MenuItemCheckBox")
private val CHOICE_ROLES = setOf("Tab", "RadioButton", "MenuItemRadio")

/** One thing on an open Sovra page, as the phone shows it: text, or a control in its native form. */
sealed interface PageItem {
    val key: String

    data class Heading(override val key: String, val text: String) : PageItem
    data class Text(override val key: String, val text: String) : PageItem
    /** A button, link or list entry: one tap presses it on the computer. */
    data class Action(val element: UiElement) : PageItem { override val key get() = element.target }
    /** A checkbox or switch, shown as a phone switch. */
    data class Toggle(val element: UiElement, val on: Boolean) : PageItem { override val key get() = element.target }
    /** A tab or radio choice. */
    data class Choice(val element: UiElement, val chosen: Boolean) : PageItem { override val key get() = element.target }
    /** A text box: the phone types into it. */
    data class Field(val element: UiElement) : PageItem { override val key get() = element.target }
    /** A picker named `<what it sets>: <what it is set to>`. Tapped, it opens its choices. */
    data class Picker(val element: UiElement, val name: String, val value: String?) : PageItem { override val key get() = element.target }
    /** An inline alert or warning message on the page. */
    data class Alert(override val key: String, val text: String) : PageItem
    /** A slider control adjusted with decrement/increment buttons (arrow keys). */
    data class Slider(val element: UiElement) : PageItem { override val key get() = element.target }
    /** Where one of the page's cards (a teammate, a model…) ends and the next begins. */
    data class Break(override val key: String) : PageItem
}

/** One choice of a picker that is open on the computer. */
data class PickerOption(
    val label: String,
    val element: UiElement,
    /** What the picker is set to now. */
    val chosen: Boolean,
)

/**
 * A picker that is open on the computer. Sovra names each of its choices while it is open
 * (a `ListBoxOption`); a picker that does not still has its search box, where the choice
 * can be typed.
 */
data class Chooser(
    val picker: UiElement,
    val name: String,
    val value: String?,
    val options: List<PickerOption>,
    val search: UiElement?,
)

/** The open Sovra page, rebuilt for the phone: never a picture of the window. */
data class SovraPage(
    /** The sidebar entry that is open ("Team"), or the page's first heading. */
    val title: String?,
    val items: List<PageItem>,
    /** The page's main scrolling region, for "Show more". */
    val scroll: UiElement?,
    /** A picker on the page whose choices are open on the computer. */
    val chooser: Chooser? = null,
)

/** Splits `Chat AI thinking: Think hard` into what a picker sets and what it is set to. */
fun pickerName(label: String): Pair<String, String?> {
    val at = label.indexOf(": ")
    if (at < 0) return label to null
    val value = label.substring(at + 2).trim()
    return label.substring(0, at).trim() to value.ifEmpty { null }
}

/** Where Sovra's sidebar ends; the open page is right of it. */
private fun sidebarEnd(snapshot: InspectResult): Double {
    sidebarScroller(snapshot)?.let { return it.bounds.x + it.bounds.width }
    val allNav = sidebarPages(snapshot, includeHidden = true)
    if (allNav.isNotEmpty()) return allNav.maxOf { it.bounds.x + it.bounds.width }
    return findChatReference(snapshot)?.let { it.bounds.x + it.bounds.width } ?: 0.0
}

/**
 * The part of the open page that scrolls, when the page names it (Models does). Such a
 * page is read whole: what is under the window's edge is listed too, and scrolled into
 * the window before it is pressed.
 */
fun pageScroller(snapshot: InspectResult): UiElement? {
    val edge = sidebarEnd(snapshot)
    return snapshot.visible()
        .filter { it.role == "ScrollView" && !it.label.isNullOrBlank() && it.bounds.x >= edge && it.bounds.width > 0 && it.bounds.height > 0 }
        .maxByOrNull { it.bounds.width * it.bounds.height }
}

/** The picker that is open on the computer, with the choices it shows. */
fun openChooser(snapshot: InspectResult): Chooser? {
    val shown = snapshot.visible()
    val picker = shown.firstOrNull { it.role == "ComboBox" && it.expanded == true && !it.label.isNullOrBlank() } ?: return null
    val (name, value) = pickerName(picker.label!!.trim())
    val options = shown.filter { it.role == "ListBoxOption" && !it.label.isNullOrBlank() && it.disabled != true }
        .sortedWith(byReadingOrder)
        .map { PickerOption(it.label!!.trim(), it, it.label.trim() == value) }
    return Chooser(picker, name, value, options, shown.firstOrNull { it.label == PICKER_SEARCH_LABEL })
}

/**
 * Read the open page: everything right of Sovra's sidebar and below its window bar, in
 * reading order. Text inside a control is that control's label, so it is not repeated.
 */
fun openPage(snapshot: InspectResult): SovraPage {
    val edge = sidebarEnd(snapshot)
    val shortcuts = pages(snapshot)
    val shortcutTargets = shortcuts.map { it.target }.toSet()
    fun sized(element: UiElement) =
        element.bounds.width > 0 && element.bounds.height > 0 && element.bounds.x >= edge && element.target !in shortcutTargets
    val onPage = snapshot.visible().filter { sized(it) && it.bounds.y >= WINDOW_BAR_HEIGHT }
    // Read every visible ScrollView on the open page whole: what has scrolled out of any
    // ScrollView's window, above or below, in its x range is listed too.
    val scroller = pageScroller(snapshot)
    val visibleScrollers = snapshot.visible().filter {
        it.role == "ScrollView" && it.bounds.x >= edge && it.bounds.width > 0 && it.bounds.height > 0
    }
    val outOfView = if (visibleScrollers.isEmpty()) emptyList() else {
        snapshot.elements.filter { el ->
            !el.visible && sized(el) && visibleScrollers.any { frame ->
                el.bounds.x >= frame.bounds.x - 0.5 &&
                    el.bounds.x + el.bounds.width <= frame.bounds.x + frame.bounds.width + 0.5
            }
        }
    }
    val combined = (onPage + outOfView).distinctBy { it.target }
    val named = snapshot.activeTabTitle?.takeIf { it.isNotBlank() }
        ?: shortcuts.firstOrNull { it.selected == true || it.checked == true }?.label?.trim()
        ?: scroller?.label?.trim()
    val page = pageOf(combined, named, choosers = true)
    // Keep scroll controls for virtualized model catalogs ("View details for ") even when
    // the outer ScrollView is labelled.
    val hasModelRows = combined.any { it.role == "Button" && it.label?.startsWith("View details for ") == true }
    return page.copy(scroll = if (scroller != null && !hasModelRows) null else page.scroll, chooser = openChooser(snapshot))
}

private val CARD_ROLES = setOf("Group", "ListItem", "Article")
private val PANE_ROLES = setOf(
    "ScrollView", "List", "ListBox", "Tree", "Grid", "Table", "Feed", "Document",
    "Group", "Region", "Main", "Complementary", "Article",
)

private data class ColumnSplit(
    val before: List<UiElement>,
    val left: List<UiElement>,
    val right: List<UiElement>,
    val after: List<UiElement>,
)

private fun distinctYRows(items: List<UiElement>): Int {
    if (items.isEmpty()) return 0
    val ys = items.map { it.bounds.y }.sorted()
    var rows = 1
    var last = ys[0]
    for (y in ys.drop(1)) {
        if (y - last > 12.0) {
            rows++
            last = y
        }
    }
    return rows
}

private fun verticalOverlap(a: UiElement, b: UiElement): Double =
    minOf(a.bounds.y + a.bounds.height, b.bounds.y + b.bounds.height) - maxOf(a.bounds.y, b.bounds.y)

/**
 * Detects genuine side-by-side non-overlapping panes (e.g. Models catalog left, Model
 * details right) while leaving card grids (e.g. Team) and inline toolbars untouched.
 */
private fun splitColumns(onPage: List<UiElement>, cards: List<UiElement>, controls: List<UiElement>): ColumnSplit? {
    if (onPage.size < 4) return null
    val minX = onPage.minOf { it.bounds.x }
    val maxX = onPage.maxOf { it.bounds.x + it.bounds.width }
    val pageWidth = maxX - minX
    if (pageWidth < 300.0) return null

    fun partition(leftMaxX: Double, rightMinX: Double, paneMinY: Double, paneMaxY: Double): ColumnSplit? {
        val before = mutableListOf<UiElement>()
        val left = mutableListOf<UiElement>()
        val right = mutableListOf<UiElement>()
        val after = mutableListOf<UiElement>()
        for (el in onPage) {
            val elMinX = el.bounds.x
            val elMaxX = el.bounds.x + el.bounds.width
            val elMaxY = el.bounds.y + el.bounds.height
            when {
                elMinX < leftMaxX - 1.0 && elMaxX > rightMinX + 1.0 -> before += el
                !el.visible && elMaxX <= rightMinX + 1.0 -> left += el
                !el.visible && elMinX >= leftMaxX - 1.0 -> right += el
                elMaxY <= paneMinY + 1.0 -> before += el
                el.bounds.y >= paneMaxY - 1.0 -> after += el
                elMaxX <= rightMinX + 1.0 -> left += el
                else -> right += el
            }
        }
        return if (left.isEmpty() || right.isEmpty()) null else ColumnSplit(before, left, right, after)
    }

    val leafItems = onPage.filter {
        it.kind == ElementKind.Action || it.kind == ElementKind.Text ||
            (it.kind == ElementKind.Content && !it.label.isNullOrBlank())
    }
    fun descendantsOf(box: UiElement) = leafItems.filter { it !== box && contains(box, it) }

    // 1. Explicit side-by-side pane containers (ScrollView / List / Group / Region…).
    val paneCandidates = onPage.filter {
        it.role in PANE_ROLES && it.bounds.height >= 200.0 && it.bounds.width < pageWidth * 0.85 &&
            (it.role == "ScrollView" || it.role == "List" || it !in cards)
    }
    for (a in paneCandidates) {
        for (b in paneCandidates) {
            if (a === b) continue
            val aMaxX = a.bounds.x + a.bounds.width
            if (aMaxX > b.bounds.x + 1.0) continue
            val overlap = verticalOverlap(a, b)
            if (overlap < minOf(a.bounds.height, b.bounds.height) * 0.5) continue
            if (descendantsOf(a).size < 2 || descendantsOf(b).size < 2) continue
            val result = partition(aMaxX, b.bounds.x, minOf(a.bounds.y, b.bounds.y), maxOf(a.bounds.y + a.bounds.height, b.bounds.y + b.bounds.height))
            if (result != null) return result
        }
    }

    // 2. One tall partial-width ScrollView paired with >= 2 ungrouped sibling items beside it.
    val sideScrollers = onPage.filter {
        it.role == "ScrollView" && it.bounds.height >= 200.0 && it.bounds.width < pageWidth * 0.85
    }
    for (s in sideScrollers) {
        val sMaxX = s.bounds.x + s.bounds.width
        val sMaxY = s.bounds.y + s.bounds.height
        val rightSide = leafItems.filter {
            it !== s && it.bounds.x >= sMaxX - 1.0 && verticalOverlap(s, it) > 0.0
        }
        if (rightSide.size >= 2) {
            val rightMinX = rightSide.minOf { it.bounds.x }
            val result = partition(sMaxX, rightMinX, s.bounds.y, sMaxY)
            if (result != null) return result
        }
        val leftSide = leafItems.filter {
            it !== s && it.bounds.x + it.bounds.width <= s.bounds.x + 1.0 && verticalOverlap(s, it) > 0.0
        }
        if (leftSide.size >= 2) {
            val leftMaxX = leftSide.maxOf { it.bounds.x + it.bounds.width }
            val result = partition(leftMaxX, s.bounds.x, s.bounds.y, sMaxY)
            if (result != null) return result
        }
    }

    // 3. Geometric fallback for virtualized lists without a ScrollView role (skip card grids!).
    val hasPeerCardRow = cards.indices.any { i ->
        (i + 1 until cards.size).any { j ->
            val a = cards[i]
            val b = cards[j]
            val disjointX = a.bounds.x + a.bounds.width <= b.bounds.x + 1.0 || b.bounds.x + b.bounds.width <= a.bounds.x + 1.0
            val overlap = verticalOverlap(a, b) >= minOf(a.bounds.height, b.bounds.height) * 0.5
            val minW = minOf(a.bounds.width, b.bounds.width)
            val maxW = maxOf(a.bounds.width, b.bounds.width)
            disjointX && overlap && maxW > 0.0 && minW / maxW >= 0.65
        }
    }
    if (hasPeerCardRow) return null

    val sorted = leafItems.filter { controls.contains(it) || (it.kind == ElementKind.Content && !it.label.isNullOrBlank()) }
        .sortedBy { it.bounds.x }
    if (sorted.size < 4) return null
    var prefixMaxX = sorted[0].bounds.x + sorted[0].bounds.width
    for (i in 1 until sorted.size) {
        val nextMinX = sorted[i].bounds.x
        if (prefixMaxX <= nextMinX + 1.0) {
            val leftBand = sorted.subList(0, i)
            val rightBand = sorted.subList(i, sorted.size)
            if (leftBand.size >= 2 && rightBand.size >= 2 &&
                distinctYRows(leftBand) >= 2 && distinctYRows(rightBand) >= 2
            ) {
                val leftMinY = leftBand.minOf { it.bounds.y }
                val leftMaxY = leftBand.maxOf { it.bounds.y + it.bounds.height }
                val rightMinY = rightBand.minOf { it.bounds.y }
                val rightMaxY = rightBand.maxOf { it.bounds.y + it.bounds.height }
                val overlap = minOf(leftMaxY, rightMaxY) - maxOf(leftMinY, rightMinY)
                if (overlap >= 80.0) {
                    val result = partition(prefixMaxX, nextMinX, minOf(leftMinY, rightMinY), maxOf(leftMaxY, rightMaxY))
                    if (result != null) return result
                }
            }
        }
        prefixMaxX = maxOf(prefixMaxX, sorted[i].bounds.x + sorted[i].bounds.width)
    }
    return null
}

private val EXACT_BACK_LABELS = setOf(
    "all projects",
    "all connections",
    "close map",
    "close details",
    "back to folders",
    "back to memories",
    "back to all models",
    "back to decisions",
    "back to plugins",
    "back to settings",
    "back to knowledge",
)

private val EXCLUDED_BACK_LABELS = setOf(
    "back to chat",
    "back to conversation",
)

/** Finds a desktop sub-page back button on `page`, excluding returns to Chat. */
fun pageBackButton(page: SovraPage): UiElement? =
    page.items.filterIsInstance<PageItem.Action>()
        .map { it.element }
        .firstOrNull { element ->
            if (element.disabled == true) return@firstOrNull false
            val lower = element.label?.trim()?.lowercase().orEmpty()
            if (lower.isEmpty() || lower in EXCLUDED_BACK_LABELS) return@firstOrNull false
            lower in EXACT_BACK_LABELS ||
                lower.startsWith("back to ") ||
                lower.startsWith("← all ")
        }

/**
 * Elements of one page, or of one part of a page, as phone items in reading order.
 * `named` is what the phone already calls it; without one the first heading names it.
 * With `pickers`, a box that offers a list of choices is something to press, not to
 * type into: pressing it opens its choices on the computer.
 */
internal fun pageOf(onPage: List<UiElement>, named: String?, pickers: Boolean = false, choosers: Boolean = false): SovraPage {
    val pageArea = if (onPage.isEmpty()) 0.0 else {
        val width = onPage.maxOf { it.bounds.x + it.bounds.width } - onPage.minOf { it.bounds.x }
        val height = onPage.maxOf { it.bounds.y + it.bounds.height } - onPage.minOf { it.bounds.y }
        width * height
    }
    val rawControls = onPage.filter { it.kind == ElementKind.Action || it.kind == ElementKind.Text }
    // Innermost card containers (`null`, `Group`, `ListItem`, `Article`) smaller than the
    // full page holding >= 1 control and >= 2 readable labels in total (counting the
    // container's own non-blank label plus non-nested labelled elements inside it). So a
    // box around a single button (even with that button's inner text node) is not a card,
    // while Team cards (controls only) and ListItem/Group rows (card label + 1 button) are.
    val nonContainerControls = rawControls.filter { it.role !in CARD_ROLES }
    val labelled = onPage.filter { el ->
        !el.label.isNullOrBlank() && nonContainerControls.none { c -> c !== el && contains(c, el) }
    }
    val holders = onPage.filter { box ->
        (box.role == null || box.role in CARD_ROLES) &&
            (pageArea <= 0.0 || box.bounds.width * box.bounds.height < pageArea * 0.9) &&
            rawControls.any { box !== it && contains(box, it) } &&
            (if (!box.label.isNullOrBlank()) 1 else 0) + labelled.count { box !== it && contains(box, it) } >= 2
    }
    val cards = holders.filter { card -> holders.none { it !== card && contains(card, it) } }
    val cardSet = cards.toSet()
    val controls = rawControls.filter { it !in cardSet }
    fun cardOf(element: UiElement): UiElement? =
        if (element in cardSet) element
        else cards.filter { it !== element && contains(it, element) }.minByOrNull { it.bounds.width * it.bounds.height }
    val plainAction = { e: UiElement -> e.kind == ElementKind.Action && e.role !in TOGGLE_ROLES && e.role !in CHOICE_ROLES }
    val orderComparator = compareBy<UiElement>(
        { (cardOf(it) ?: it).bounds.y }, { (cardOf(it) ?: it).bounds.x },
        {
            when {
                it in cardSet -> -1
                cardOf(it) == null -> 0
                it.kind == ElementKind.Content -> 0
                plainAction(it) -> 1
                else -> 2
            }
        },
        { it.bounds.y }, { it.bounds.x },
    )

    val items = mutableListOf<PageItem>()
    val seenActions = mutableSetOf<String>()
    var lastText: String? = null
    var lastCard: UiElement? = null

    fun emit(elements: List<UiElement>) {
        for (element in elements.sortedWith(orderComparator)) {
            val label = element.label?.trim().orEmpty()
            val item: PageItem? = when {
                element in cardSet -> {
                    if (label.isEmpty()) null
                    else {
                        val hasChildLabel = elements.any { child ->
                            child !== element && child.kind == ElementKind.Content &&
                                contains(element, child) &&
                                child.label?.trim().equals(label, ignoreCase = true) &&
                                controls.none { c -> c !== child && contains(c, child) }
                        }
                        if (hasChildLabel) null else PageItem.Text(element.target, label)
                    }
                }
                // A picker says what it is set to; its choices open in the phone's chooser.
                choosers && element.role == "ComboBox" ->
                    if (label.isEmpty()) null else pickerName(label).let { (name, value) -> PageItem.Picker(element, name, value) }
                // An open picker's choices and its search box are offered by the chooser.
                choosers && (element.role == "ListBoxOption" || element.label == PICKER_SEARCH_LABEL) -> null
                pickers && element.role == "ComboBox" -> if (label.isEmpty()) null else PageItem.Action(element)
                element.role == "Alert" -> if (label.isEmpty()) null else PageItem.Alert(element.target, label)
                element.role == "Slider" -> PageItem.Slider(element)
                element.kind == ElementKind.Text -> PageItem.Field(element)
                element.kind == ElementKind.Scroll -> null
                label.isEmpty() -> null
                element.role in TOGGLE_ROLES -> PageItem.Toggle(element, element.checked == true)
                element.role in CHOICE_ROLES -> PageItem.Choice(element, element.selected == true || element.checked == true)
                // A button that says whether it is the chosen one (Quick rules or Laya) is a choice.
                choosers && element.role == "Button" && element.checked != null -> PageItem.Choice(element, element.checked == true)
                // A button already offered on the page or in the same card (a header and an empty
                // state) is one choice; the same button in different cards (Edit per teammate) is not.
                element.kind == ElementKind.Action -> {
                    val inCard = cardOf(element)?.target?.let { "$it|$label" }
                    if (label in seenActions || (inCard != null && inCard in seenActions)) null
                    else PageItem.Action(element).also { seenActions += inCard ?: label }
                }
                controls.any { it !== element && contains(it, element) } -> null
                label == lastText -> null
                element.role == "Heading" -> PageItem.Heading(element.target, label)
                else -> PageItem.Text(element.target, label)
            }
            if (item != null) {
                val card = cardOf(element)
                if (card !== lastCard && items.isNotEmpty() && (card != null || lastCard != null) && items.lastOrNull() !is PageItem.Break) {
                    items += PageItem.Break("break-${element.target}")
                }
                lastCard = card
                items += item
                lastText = (item as? PageItem.Text)?.text ?: (item as? PageItem.Heading)?.text ?: (item as? PageItem.Alert)?.text
            }
        }
    }

    val split = splitColumns(onPage, cards, controls)
    if (split != null) {
        emit(split.before)
        val beforeLeft = items.size
        lastCard = null
        lastText = null
        emit(split.left)
        val leftCount = items.size - beforeLeft
        val beforeRight = items.size
        lastCard = null
        lastText = null
        if (leftCount > 0 && items.lastOrNull() !is PageItem.Break) {
            items += PageItem.Break("pane-break-${split.right.first().target}")
        }
        emit(split.right)
        if (items.size == beforeRight && items.lastOrNull() is PageItem.Break) {
            items.removeAt(items.lastIndex)
        }
        lastCard = null
        lastText = null
        emit(split.after)
    } else {
        emit(onPage)
    }

    // The virtual model list exposes its rows as controls, even when the list itself has no scroll role.
    val modelRow = onPage.firstOrNull { it.role == "Button" && it.label?.startsWith("View details for ") == true }
    val scroll = modelRow ?: onPage.filter { it.kind == ElementKind.Scroll }.maxByOrNull { it.bounds.width * it.bounds.height }
    val title = named ?: items.firstNotNullOfOrNull { (it as? PageItem.Heading)?.text }
    // The title is shown above the page; do not repeat it as the first heading.
    val first = items.firstOrNull()
    if (title != null && ((first as? PageItem.Heading)?.text == title || (first as? PageItem.Text)?.text == title)) items.removeAt(0)
    while (items.firstOrNull() is PageItem.Break) items.removeAt(0)
    while (items.lastOrNull() is PageItem.Break) items.removeAt(items.lastIndex)
    return SovraPage(title, items, scroll)
}

private val ONE_PLURAL = Regex("""(^|[^\d.,])1 ([A-Za-z]{3,}[^s\W])s\b""")

/** A label as the phone shows it: "Web search, 1 skills" reads "Web search, 1 skill". */
fun tidyLabel(label: String): String = ONE_PLURAL.replace(label) { "${it.groupValues[1]}1 ${it.groupValues[2]}" }
