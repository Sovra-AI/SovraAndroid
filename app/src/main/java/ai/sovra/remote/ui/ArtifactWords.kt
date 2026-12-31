/*
 * What the Artifacts pages decide, kept apart from how they draw it: how many tiles fit, which
 * words an item gets, and what a tile may show of an item's text.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.LibraryKind
import ai.sovra.remote.protocol.RichBlock
import ai.sovra.remote.protocol.parseRichBlocks
import ai.sovra.remote.protocol.parseRichInline
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle as JavaTextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Space between two tiles, in dp. */
internal const val TILE_GAP = 14f

/** Narrower than this, two tiles side by side cannot hold a title. */
private const val TILE_MIN = 128f

/** A third and later column needs this much for every tile. */
private const val TILE_ROOMY = 170f

/** Text may grow this much before a tile has to grow with it. */
private const val TILE_TEXT_SLACK = 1.4f

/**
 * Two tiles on a phone, then four or six, and one when the text is very large. Even counts leave
 * a gap in the middle, where a folding screen folds.
 */
internal fun galleryColumns(width: Float, fontScale: Float): Int {
    val grown = (fontScale / TILE_TEXT_SLACK).coerceAtLeast(1f)
    fun fitting(tile: Float) = ((width + TILE_GAP) / (tile * grown + TILE_GAP)).toInt()
    if (fitting(TILE_MIN) < 2) return 1
    return fitting(TILE_ROOMY).let { it - it % 2 }.coerceAtLeast(2)
}

/** Rows while an item is read beside the list, and in a pane too narrow for two tiles. */
internal fun showsRows(selected: Boolean, pane: Float): Boolean = selected || pane < 2 * TILE_MIN + TILE_GAP

/** Kinds whose text says something at a glance. The others show their icon. */
private val PREVIEWED = setOf("Document", "Checklist", "Table", "Code", "Data", "Diagram", "Note", "Workflow", "Screen")

internal fun hasPreview(kind: LibraryKind, detail: String): Boolean = when (kind) {
    LibraryKind.Saved -> detail in PREVIEWED
    LibraryKind.Note, LibraryKind.Meeting -> true
    LibraryKind.File, LibraryKind.Folder, LibraryKind.Recording -> false
}

/** A preview waits for the list and for anything the person asked for. */
internal fun previewMayLoad(visible: Boolean, listLoading: Boolean, disabled: Boolean): Boolean =
    visible && !listLoading && !disabled

internal enum class PreviewLook { Heading, Body, Done, ToDo, Step, Cells }

/** One line on a tile. [value] is a table's second column. [number] is a step's place. */
internal data class PreviewLine(val look: PreviewLook, val text: String, val value: String = "", val number: Int = 0)

/** Lines kept for a tile. The last ones run off its lower edge. */
internal const val PREVIEW_LINES = 5

/** Enough text for [PREVIEW_LINES]. The rest of a long reply is not read. */
private const val PREVIEW_TEXT = 4_096
private const val PREVIEW_LINE = 80

internal fun holdsPairingLink(text: String): Boolean = text.contains("sovra://remote-control", ignoreCase = true)

/** The first lines of an item, without markup. Empty when the tile should show its icon. */
internal fun previewLines(kind: LibraryKind, detail: String, title: String, text: String): List<PreviewLine> {
    if (!hasPreview(kind, detail) || holdsPairingLink(text)) return emptyList()
    // A line cut in the middle by the limit is left out.
    val start = if (text.length <= PREVIEW_TEXT) text else text.take(PREVIEW_TEXT).let { it.substringBeforeLast('\n', it) }
    val lines = when (if (kind == LibraryKind.Saved) detail else "") {
        "Table" -> csvRows(start).map { cells(it) }
        "Code", "Data", "Diagram", "Screen" -> start.lines().map { PreviewLine(PreviewLook.Body, it.replace("\t", "  ")) }
        // A workflow the computer could not read comes as its saved data, which is not for reading.
        "Workflow" -> if (start.trimStart().startsWith("{")) emptyList() else start.lines()
            .filter { it.isNotBlank() && !it.startsWith("This is a workflow.") }
            .mapIndexed { index, line -> PreviewLine(PreviewLook.Step, line, number = index + 1) }
        else -> parseRichBlocks(start).flatMap(::blockLines)
    }
    return lines
        .map { it.copy(text = it.text.trimEnd().take(PREVIEW_LINE), value = it.value.trim().take(PREVIEW_LINE)) }
        .filter { it.text.isNotBlank() || it.value.isNotBlank() }
        // The title already stands at the top of the page.
        .let { if (it.firstOrNull()?.look == PreviewLook.Heading && it.first().text.trim().equals(title.trim(), true)) it.drop(1) else it }
        .take(PREVIEW_LINES)
}

private val HEADING = Regex("""^ {0,3}#{1,6}\s+(.+?)(?:\s+#+)?\s*$""")

/** [text] without a first heading that only repeats [title], which already stands over it. */
internal fun withoutTitle(text: String, title: String): String {
    val start = text.trimStart('\n', '\r')
    val words = HEADING.find(start.lineSequence().first())?.groupValues?.get(1) ?: return text
    if (!plain(words).trim().equals(title.trim(), true)) return text
    return start.substringAfter('\n', "").ifBlank { text }
}

private fun plain(text: String) = parseRichInline(text).joinToString("") { it.text }

private fun cells(row: List<String>) =
    PreviewLine(PreviewLook.Cells, row.firstOrNull().orEmpty(), row.getOrNull(1).orEmpty())

private fun blockLines(block: RichBlock): List<PreviewLine> = when (block) {
    is RichBlock.Heading -> listOf(PreviewLine(PreviewLook.Heading, plain(block.text)))
    is RichBlock.Paragraph -> plain(block.text).lines().map { PreviewLine(PreviewLook.Body, it) }
    is RichBlock.Quote -> plain(block.text).lines().map { PreviewLine(PreviewLook.Body, it) }
    is RichBlock.Code -> block.text.lines().map { PreviewLine(PreviewLook.Body, it) }
    is RichBlock.ListBlock -> block.items.map {
        val words = plain(it.text)
        when {
            it.checked != null -> PreviewLine(if (it.checked) PreviewLook.Done else PreviewLook.ToDo, words)
            it.ordered -> PreviewLine(PreviewLook.Step, words, number = it.orderIndex)
            else -> PreviewLine(PreviewLook.Body, "• $words")
        }
    }
    is RichBlock.Table -> (listOf(block.header) + block.rows).map { row -> cells(row.map(::plain)) }
    RichBlock.Rule -> emptyList()
}

/** A saved table reaches the phone as comma-separated text, with quotes around cells that need them. */
internal fun csvRows(text: String): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    fun endCell() { row.add(cell.toString().trim()); cell.clear() }
    fun endRow() { endCell(); if (row.any(String::isNotEmpty)) rows.add(row); row = mutableListOf() }
    var at = 0
    while (at < text.length) {
        val c = text[at]
        when {
            quoted && c == '"' && text.getOrNull(at + 1) == '"' -> { cell.append('"'); at++ }
            c == '"' -> quoted = !quoted
            !quoted && c == ',' -> endCell()
            !quoted && c == '\n' -> endRow()
            c == '\n' || c == '\r' -> cell.append(' ')
            else -> cell.append(c)
        }
        at++
    }
    endRow()
    return rows
}

/** Large text gets a second line for a name, and so does an item whose page does not say more of it. */
internal fun titleLines(fontScale: Float, hasPage: Boolean): Int = if (fontScale >= 1.3f || !hasPage) 2 else 1

/**
 * The place in the list to keep when the page gives way to another: 0 at the top, otherwise one more
 * than the number of the first item in view. [over] lines stand above the first item.
 */
internal fun listPlace(line: Int, offset: Int, over: Int): Int = if (line < over || line == over && offset == 0) 0 else line - over + 1

/** The line to begin at for a [place] kept by [listPlace], with [over] lines above the first item. The top shows them all. */
internal fun firstLine(place: Int, over: Int): Int = if (place == 0) 0 else over + place - 1

/** What is read as code lies on a dark page. */
internal fun readsAsCode(kind: LibraryKind, detail: String): Boolean =
    kind == LibraryKind.Saved && detail in setOf("Code", "Data", "Diagram")

/**
 * The line under a tile's name: "Edited 2 hours ago · Kitchen". The page over it shows the kind,
 * and [artifactCaption] says it to a screen reader. A recording says where it plays, and what has
 * no time of its own says what it is.
 */
internal fun tileCaption(
    item: LibraryItem, projects: List<String>, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault(),
): String {
    val kind = item.detail.ifBlank { item.kind.label }
    val first = when (item.kind) {
        LibraryKind.Recording -> "Play on computer"
        LibraryKind.Saved, LibraryKind.Meeting -> editedWords(item.updated, now, zone, locale) ?: kind
        LibraryKind.Note, LibraryKind.File, LibraryKind.Folder -> kind
    }
    val place = projects.firstOrNull()?.let { if (projects.size > 1) "$it +${projects.size - 1}" else it }
    return listOfNotNull(first, place).joinToString(" · ")
}

/** "Edited 2 hours ago", as the desktop says it. Null when the computer gave no time. */
internal fun editedWords(then: Long, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String? {
    if (then <= 0) return null
    val day = Instant.ofEpochMilli(then).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(day, Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
    val minutes = (now - then) / 60_000
    val ago = when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        days < 1 && minutes < 120 -> "1 hour ago"
        days < 1 -> "${minutes / 60} hours ago"
        days == 1L -> "yesterday"
        days < 7 -> day.dayOfWeek.getDisplayName(JavaTextStyle.FULL, locale)
        else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    }
    return "Edited $ago"
}

/** What **Make something new** offers, and the start of the sentence it puts in the message box. The same words as on the desktop. */
internal enum class Make(val label: String, val says: String, val words: String) {
    Document("Document", "Make a new document", "Write a document about "),
    Checklist("Checklist", "Make a new checklist", "Make a checklist for "),
    Table("Table", "Make a new table", "Make a table of "),
    WebPage("Web page", "Make a new web page", "Make a web page for "),
    Picture("Picture", "Make a new picture", "Draw a picture of "),
    Diagram("Diagram", "Make a new diagram", "Draw a diagram of "),
    Code("Code", "Make new code", "Write a program that "),
    /** Only opens a chat. */
    Other("Other", "Make something else", ""),
}

/** Over everything and over saved work, which is what is made here: a search, another filter and an open item need the room, and a project has its own chats. */
internal fun showsMakes(project: String?, scope: String?, filter: LibraryKind?, search: String, selected: Boolean): Boolean =
    project == null && scope == null && (filter == null || filter == LibraryKind.Saved) && search.isBlank() && !selected

/** The least width of one thing to make, so that its name fits at this text size. */
internal fun makeWidth(fontScale: Float): Float = 84f * (fontScale / 1.1f).coerceAtLeast(1f)

/** All of them side by side where there is room. Otherwise the row scrolls sideways. */
internal fun makesFit(width: Float, fontScale: Float, gap: Float): Boolean =
    width >= Make.entries.size * makeWidth(fontScale) + (Make.entries.size - 1) * gap

/**
 * "Document · 2 h ago". The computer does not send who made an item, so this does not guess.
 * Notes, files and folders carry the time their project last changed, not their own: it is left out.
 */
internal fun artifactCaption(item: LibraryItem, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
    val changed = changedWords(item.updated, now, zone, locale)
    return when (item.kind) {
        LibraryKind.Recording -> listOf("Recording", "Play on computer", item.detail, changed)
        LibraryKind.Saved, LibraryKind.Meeting -> listOf(item.detail.ifBlank { item.kind.label }, changed)
        LibraryKind.Note, LibraryKind.File, LibraryKind.Folder -> listOf(item.detail.ifBlank { item.kind.label })
    }.filterNot { it.isNullOrBlank() }.joinToString(" · ")
}

/** "2 h ago" within a week, then the date. Null when the computer gave no time. */
internal fun changedWords(then: Long, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String? = when {
    then <= 0 -> null
    now - then < 7 * 24 * 60 * 60_000L -> agoWords(then, now)
    else -> Instant.ofEpochMilli(then).atZone(zone).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
}

/** Text written with headings and lists is laid out. Code, data and extracted files stay as they are. */
internal fun readsAsDocument(kind: LibraryKind, detail: String): Boolean = when (kind) {
    LibraryKind.Saved -> detail == "Document" || detail == "Checklist" || detail == "Note"
    LibraryKind.Note, LibraryKind.Meeting -> true
    LibraryKind.File, LibraryKind.Folder, LibraryKind.Recording -> false
}

/** The bottom bar puts words under its icons, or beside them where the page is short. */
internal fun barStacks(height: Float): Boolean = height >= 480f

/** The word beside the back arrow: the place [label] ("Back to artifacts") goes back to. */
internal fun backWord(label: String): String = label.removePrefix("Back to ").replaceFirstChar { it.uppercase() }
