/*
 * A small, safe Markdown subset for Sovra's replies on the phone: headings, paragraphs,
 * quotes, horizontal rules, nested bullet/numbered/task lists, fenced code with language
 * tags, and tables; bold, italic, strike, inline code, and safe http/https links.
 * HTML is not interpreted — tags stay text.
 *
 * Legacy `Block`, `Span`, `parseBlocks` and `parseInline` stay unchanged for backwards
 * compatibility with spoken-reply helpers and parity tests. Use `parseRichBlocks` and
 * `parseRichInline` for the full rendered feature set.
 */
package ai.sovra.remote.protocol

sealed interface Block {
    data class Heading(val level: Int, val text: String) : Block
    data class Paragraph(val text: String) : Block
    data class Bullets(val ordered: Boolean, val items: List<String>) : Block
    data class Code(val language: String?, val text: String) : Block
    data class Table(val header: List<String>, val rows: List<List<String>>) : Block
    data class Quote(val text: String) : Block
}

data class Span(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
)

data class MarkdownListItem(
    val text: String,
    val depth: Int = 0,
    val ordered: Boolean = false,
    val orderIndex: Int = 1,
    val checked: Boolean? = null,
)

sealed interface RichBlock {
    data class Heading(val level: Int, val text: String) : RichBlock
    data class Paragraph(val text: String) : RichBlock
    data class ListBlock(val items: List<MarkdownListItem>) : RichBlock
    data class Code(val text: String, val language: String? = null) : RichBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : RichBlock
    data class Quote(val text: String) : RichBlock
    data object Rule : RichBlock
}

data class RichSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
    val url: String? = null,
)

private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
private val BULLET = Regex("^\\s*[-*•]\\s+(.*)$")
private val NUMBERED = Regex("^\\s*\\d+[.)]\\s+(.*)$")
private val TABLE_ROW = Regex("^\\s*\\|.*\\|\\s*$")
private val TABLE_RULE = Regex("^\\s*\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)*\\|?\\s*$")
private val QUOTE = Regex("^\\s*>(\\s)?(.*)$")

private val RICH_HEADING = Regex("^ {0,3}(#{1,6})\\s+(.*)$")
private val RICH_QUOTE = Regex("^ {0,3}>(\\s)?(.*)$")
private val RICH_RULE = Regex("^ {0,3}((\\*[ \\t]*){3,}|(-[ \\t]*){3,}|(_[ \\t]*){3,})$")
private val RICH_TASK = Regex("^([ \\t]*)[-*•]\\s+\\[([ xX])\\]\\s+(.*)$")
private val RICH_BULLET = Regex("^([ \\t]*)[-*•]\\s+(.*)$")
private val RICH_NUMBERED = Regex("^([ \\t]*)(\\d+)[.)]\\s+(.*)$")
private val RICH_FENCE_OPEN = Regex("^ {0,3}(`{3,}|~{3,})(.*)$")
private val HTTP_SCHEME = Regex("(?i)^https?://")

private fun cells(line: String) = line.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }

private fun indentDepth(leading: String): Int {
    var spaces = 0
    for (ch in leading) {
        spaces += if (ch == '\t') 2 else 1
    }
    return (spaces / 2).coerceIn(0, 6)
}

/**
 * Returns a trimmed URL only when it uses the `http` or `https` scheme with a non-blank host
 * and no whitespace or control characters. Everything else (`javascript:`, `file:`, `data:`,
 * relative paths, malformed URLs) is rejected and returns `null`.
 */
fun safeLinkUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { it <= ' ' || it == '\u007F' }) return null
    val schemeMatch = HTTP_SCHEME.find(trimmed) ?: return null
    val afterScheme = trimmed.substring(schemeMatch.range.last + 1)
    val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    val host = authority.substringAfterLast('@').substringBefore(':')
    if (host.isBlank() || authority.startsWith(':')) return null
    return trimmed
}

private fun closingFence(line: String, fenceChar: Char, fenceLen: Int): Boolean {
    val trimmed = line.trimStart(' ')
    val leadingSpaces = line.length - trimmed.length
    if (leadingSpaces > 3) return false
    var count = 0
    while (count < trimmed.length && trimmed[count] == fenceChar) count++
    if (count < fenceLen) return false
    return trimmed.substring(count).isBlank()
}

fun parseBlocks(markdown: String): List<Block> {
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val blocks = mutableListOf<Block>()
    val paragraph = mutableListOf<String>()
    fun flush() {
        if (paragraph.isNotEmpty()) blocks += Block.Paragraph(paragraph.joinToString("\n"))
        paragraph.clear()
    }
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        if (line.trim().startsWith("```")) {
            flush()
            val fenceInfo = line.trim().removePrefix("```").trim()
            val language = fenceInfo.substringBefore(' ').substringBefore('\t').takeIf { it.isNotEmpty() }
            val code = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) code += lines[i++]
            blocks += Block.Code(language, code.joinToString("\n"))
            i++
            continue
        }
        if (TABLE_ROW.matches(line) && i + 1 < lines.size && TABLE_RULE.matches(lines[i + 1])) {
            flush()
            val header = cells(line)
            val rows = mutableListOf<List<String>>()
            i += 2
            while (i < lines.size && TABLE_ROW.matches(lines[i])) rows += cells(lines[i++])
            blocks += Block.Table(header, rows)
            continue
        }
        val heading = HEADING.matchEntire(line)
        if (heading != null) {
            flush()
            blocks += Block.Heading(heading.groupValues[1].length, heading.groupValues[2].trim())
            i++
            continue
        }
        val quote = QUOTE.matchEntire(line)
        if (quote != null) {
            flush()
            // Group 1 is the one optional space after `>`; the words are group 2.
            val item = quote.groupValues[2]
            val last = blocks.lastOrNull()
            if (last is Block.Quote) blocks[blocks.lastIndex] = Block.Quote(last.text + "\n" + item)
            else blocks += Block.Quote(item)
            i++
            continue
        }
        val bullet = BULLET.matchEntire(line)
        val numbered = if (bullet == null) NUMBERED.matchEntire(line) else null
        if (bullet != null || numbered != null) {
            flush()
            val ordered = numbered != null
            val item = (bullet ?: numbered)!!.groupValues[1].trim()
            val last = blocks.lastOrNull()
            if (last is Block.Bullets && last.ordered == ordered) blocks[blocks.lastIndex] = last.copy(items = last.items + item)
            else blocks += Block.Bullets(ordered, listOf(item))
            i++
            continue
        }
        if (line.isBlank()) flush() else paragraph += line
        i++
    }
    flush()
    return blocks
}

/**
 * Rich block parser supporting balanced fenced code blocks with language identifiers,
 * horizontal rules, task lists, nested bullet and numbered lists, quotes, headings,
 * tables, and paragraphs.
 */
fun parseRichBlocks(markdown: String): List<RichBlock> {
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val blocks = mutableListOf<RichBlock>()
    val paragraph = mutableListOf<String>()
    val listItems = mutableListOf<MarkdownListItem>()
    val orderedCounters = mutableMapOf<Int, Int>()

    fun flushParagraph() {
        if (paragraph.isNotEmpty()) {
            blocks += RichBlock.Paragraph(paragraph.joinToString("\n"))
            paragraph.clear()
        }
    }

    fun flushList() {
        if (listItems.isNotEmpty()) {
            blocks += RichBlock.ListBlock(listItems.toList())
            listItems.clear()
            orderedCounters.clear()
        }
    }

    fun flush() {
        flushParagraph()
        flushList()
    }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val fenceOpen = RICH_FENCE_OPEN.matchEntire(line)
        if (fenceOpen != null) {
            val marker = fenceOpen.groupValues[1]
            val fenceChar = marker[0]
            val info = fenceOpen.groupValues[2]
            // Backtick fence info strings may not contain backticks per CommonMark.
            if (fenceChar != '`' || !info.contains('`')) {
                flush()
                val language = info.trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotEmpty() }
                val code = mutableListOf<String>()
                i++
                while (i < lines.size && !closingFence(lines[i], fenceChar, marker.length)) {
                    code += lines[i++]
                }
                blocks += RichBlock.Code(code.joinToString("\n"), language)
                if (i < lines.size) i++
                continue
            }
        }
        if (TABLE_ROW.matches(line) && i + 1 < lines.size && TABLE_RULE.matches(lines[i + 1])) {
            flush()
            val header = cells(line)
            val rows = mutableListOf<List<String>>()
            i += 2
            while (i < lines.size && TABLE_ROW.matches(lines[i])) rows += cells(lines[i++])
            blocks += RichBlock.Table(header, rows)
            continue
        }
        if (RICH_RULE.matches(line)) {
            flush()
            blocks += RichBlock.Rule
            i++
            continue
        }
        val heading = RICH_HEADING.matchEntire(line)
        if (heading != null) {
            flush()
            blocks += RichBlock.Heading(heading.groupValues[1].length, heading.groupValues[2].trim())
            i++
            continue
        }
        val quote = RICH_QUOTE.matchEntire(line)
        if (quote != null) {
            flush()
            val item = quote.groupValues[2]
            val last = blocks.lastOrNull()
            if (last is RichBlock.Quote) blocks[blocks.lastIndex] = RichBlock.Quote(last.text + "\n" + item)
            else blocks += RichBlock.Quote(item)
            i++
            continue
        }
        val task = RICH_TASK.matchEntire(line)
        if (task != null) {
            flushParagraph()
            val depth = indentDepth(task.groupValues[1])
            orderedCounters.keys.removeAll { it > depth }
            val checked = task.groupValues[2].equals("x", ignoreCase = true)
            listItems += MarkdownListItem(
                text = task.groupValues[3].trim(),
                depth = depth,
                ordered = false,
                checked = checked,
            )
            i++
            continue
        }
        val bullet = RICH_BULLET.matchEntire(line)
        if (bullet != null) {
            flushParagraph()
            val depth = indentDepth(bullet.groupValues[1])
            orderedCounters.keys.removeAll { it > depth }
            listItems += MarkdownListItem(
                text = bullet.groupValues[2].trim(),
                depth = depth,
                ordered = false,
            )
            i++
            continue
        }
        val numbered = RICH_NUMBERED.matchEntire(line)
        if (numbered != null) {
            flushParagraph()
            val depth = indentDepth(numbered.groupValues[1])
            orderedCounters.keys.removeAll { it > depth }
            val parsedNum = numbered.groupValues[2].toIntOrNull() ?: 1
            val prev = orderedCounters[depth]
            val index = if (prev == null) parsedNum else prev + 1
            orderedCounters[depth] = index
            listItems += MarkdownListItem(
                text = numbered.groupValues[3].trim(),
                depth = depth,
                ordered = true,
                orderIndex = index,
            )
            i++
            continue
        }
        if (line.isBlank()) {
            flush()
        } else {
            flushList()
            paragraph += line
        }
        i++
    }
    flush()
    return blocks
}

// Longer markers are tried first so `**` is not read as italic. ASCII classes match the Swift port.
private val INLINE = Regex(
    """(\*\*[^*\n]+\*\*|__[^_\n]+__|~~[^~\n]+~~|\[[^\]\n]+\]\([^)\n]+\)|`[^`\n]+`|(?<![A-Za-z0-9_*])\*[^* \t\n\x0B\f\r][^*\n]*\*(?![A-Za-z0-9_*])|(?<![A-Za-z0-9_])_[^_ \t\n\x0B\f\r][^_\n]*_(?![A-Za-z0-9_]))""",
)

private val RICH_INLINE = Regex(
    """(\*\*[^*\n]+\*\*|__[^_\n]+__|~~[^~\n]+~~|\[[^\]\n]+\]\((?:[^()\n]+|\([^()\n]*\))+\)|`[^`\n]+`|(?<![A-Za-z0-9_*])\*[^* \t\n\x0B\f\r][^*\n]*\*(?![A-Za-z0-9_*])|(?<![A-Za-z0-9_])_[^_ \t\n\x0B\f\r][^_\n]*_(?![A-Za-z0-9_]))""",
)

fun parseInline(text: String): List<Span> {
    val spans = mutableListOf<Span>()
    var last = 0
    for (match in INLINE.findAll(text)) {
        if (match.range.first > last) spans += Span(text.substring(last, match.range.first))
        val token = match.value
        val link = token.indexOf("](")
        spans += when {
            token.startsWith("[") && link > 0 -> Span(token.substring(1, link))
            token.startsWith("**") || token.startsWith("__") -> Span(token.substring(2, token.length - 2), bold = true)
            token.startsWith("~~") -> Span(token.substring(2, token.length - 2), strike = true)
            token.startsWith("`") -> Span(token.substring(1, token.length - 1), code = true)
            else -> Span(token.substring(1, token.length - 1), italic = true)
        }
        last = match.range.last + 1
    }
    if (last < text.length) spans += Span(text.substring(last))
    return spans.ifEmpty { listOf(Span(text)) }
}

/**
 * Rich inline parser preserving bold, italic, strike, inline code and safe `http`/`https`
 * links. Links with unsafe schemes (`javascript:`, `file:`, etc.) keep their label text
 * with `url = null`.
 */
fun parseRichInline(text: String): List<RichSpan> {
    val spans = mutableListOf<RichSpan>()
    var last = 0
    for (match in RICH_INLINE.findAll(text)) {
        if (match.range.first > last) spans += RichSpan(text.substring(last, match.range.first))
        val token = match.value
        val link = token.indexOf("](")
        spans += when {
            token.startsWith("[") && link > 0 && token.endsWith(")") -> {
                val label = token.substring(1, link)
                val rawUrl = token.substring(link + 2, token.length - 1)
                RichSpan(label, url = safeLinkUrl(rawUrl))
            }
            token.startsWith("**") || token.startsWith("__") -> RichSpan(token.substring(2, token.length - 2), bold = true)
            token.startsWith("~~") -> RichSpan(token.substring(2, token.length - 2), strike = true)
            token.startsWith("`") -> RichSpan(token.substring(1, token.length - 1), code = true)
            else -> RichSpan(token.substring(1, token.length - 1), italic = true)
        }
        last = match.range.last + 1
    }
    if (last < text.length) spans += RichSpan(text.substring(last))
    return spans.ifEmpty { listOf(RichSpan(text)) }
}
