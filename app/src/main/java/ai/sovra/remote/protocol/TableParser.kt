/*
 * Pure CSV / TSV / Markdown table parser with bounded rows and columns so large
 * files never exhaust memory when rendered inline or in the full-screen viewer.
 */
package ai.sovra.remote.protocol

import java.util.Locale

data class ParsedTable(
    val headers: List<String>,
    val rows: List<List<String>>,
    val truncatedRows: Boolean = false,
    val truncatedColumns: Boolean = false,
) {
    val isEmpty: Boolean get() = headers.isEmpty() && rows.isEmpty()
}

private val MD_TABLE_RULE = Regex("^\\s*\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)*\\|?\\s*$")

fun parseTable(
    text: String,
    fileName: String = "",
    mime: String = "",
    maxRows: Int = 500,
    maxCols: Int = 40,
): ParsedTable {
    val normalized = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
    if (normalized.isBlank()) return ParsedTable(emptyList(), emptyList())

    val safeMaxRows = maxRows.coerceAtLeast(1)
    val safeMaxCols = maxCols.coerceAtLeast(1)
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val m = mime.lowercase(Locale.ROOT).substringBefore(';').trim()

    val lines = normalized.split('\n')
    val firstNonBlankIdx = lines.indexOfFirst { it.isNotBlank() }
    if (firstNonBlankIdx < 0) return ParsedTable(emptyList(), emptyList())

    // 1. Check Markdown pipe table first.
    if (ext == "md" || ext == "markdown" || m == "text/markdown" ||
        (firstNonBlankIdx + 1 < lines.size &&
            lines[firstNonBlankIdx].contains('|') &&
            MD_TABLE_RULE.matches(lines[firstNonBlankIdx + 1]))
    ) {
        val md = parseMarkdownTable(lines, firstNonBlankIdx, safeMaxRows, safeMaxCols)
        if (md != null) return md
    }

    // 2. Choose delimiter for TSV vs CSV.
    val delimiter = when {
        ext == "tsv" || m == "text/tab-separated-values" -> '\t'
        ext == "csv" || m == "text/csv" -> ','
        lines[firstNonBlankIdx].count { it == '\t' } > lines[firstNonBlankIdx].count { it == ',' } -> '\t'
        else -> ','
    }
    return parseDelimited(normalized, delimiter, safeMaxRows, safeMaxCols)
}

private fun parseMarkdownTable(
    lines: List<String>,
    startIndex: Int,
    maxRows: Int,
    maxCols: Int,
): ParsedTable? {
    if (startIndex + 1 >= lines.size) return null
    val headerLine = lines[startIndex]
    val ruleLine = lines[startIndex + 1]
    if (!headerLine.contains('|') || !MD_TABLE_RULE.matches(ruleLine)) return null

    var truncatedCols = false
    fun splitRow(line: String): List<String> {
        val raw = line.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }
        if (raw.size > maxCols) {
            truncatedCols = true
            return raw.take(maxCols)
        }
        return raw
    }

    val headers = splitRow(headerLine)
    val rows = mutableListOf<List<String>>()
    var truncatedRows = false
    var i = startIndex + 2
    while (i < lines.size) {
        val line = lines[i]
        if (line.isBlank() || !line.contains('|')) break
        if (rows.size >= maxRows) {
            truncatedRows = true
            break
        }
        rows += splitRow(line)
        i++
    }
    return ParsedTable(headers, normalizeRowWidths(headers.size, rows), truncatedRows, truncatedCols)
}

private fun parseDelimited(
    input: String,
    delimiter: Char,
    maxRows: Int,
    maxCols: Int,
): ParsedTable {
    val allRows = mutableListOf<List<String>>()
    var truncatedRows = false
    var truncatedCols = false

    val row = mutableListOf<String>()
    val cell = StringBuilder()
    var inQuotes = false
    var rowOverflow = false
    var i = 0
    val len = input.length

    fun finishCell() {
        if (row.size < maxCols) {
            row += cell.toString()
        } else {
            rowOverflow = true
        }
        cell.setLength(0)
    }

    fun finishRow() {
        // Ignore trailing completely empty line.
        val emptyLine = row.isEmpty() && cell.isEmpty()
        if (!emptyLine) {
            finishCell()
            if (rowOverflow) truncatedCols = true
            if (allRows.size < maxRows + 1) { // +1 for header row
                allRows += row.toList()
            } else {
                truncatedRows = true
            }
        }
        row.clear()
        rowOverflow = false
        cell.setLength(0)
    }

    while (i < len && !truncatedRows) {
        val ch = input[i]
        when {
            inQuotes -> {
                if (ch == '"') {
                    if (i + 1 < len && input[i + 1] == '"') {
                        cell.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    cell.append(ch)
                }
            }
            ch == '"' && cell.isEmpty() -> {
                inQuotes = true
            }
            ch == delimiter -> {
                finishCell()
            }
            ch == '\n' -> {
                finishRow()
            }
            else -> {
                cell.append(ch)
            }
        }
        i++
    }
    if (!truncatedRows && (row.isNotEmpty() || cell.isNotEmpty())) {
        finishRow()
    }

    if (allRows.isEmpty()) return ParsedTable(emptyList(), emptyList())
    val headers = allRows.first()
    val dataRows = if (allRows.size > 1) allRows.subList(1, allRows.size) else emptyList()
    val width = maxOf(headers.size, dataRows.maxOfOrNull { it.size } ?: 0).coerceAtMost(maxCols)
    val paddedHeaders = if (headers.size < width) headers + List(width - headers.size) { "" } else headers
    return ParsedTable(
        headers = paddedHeaders,
        rows = normalizeRowWidths(width, dataRows),
        truncatedRows = truncatedRows,
        truncatedColumns = truncatedCols,
    )
}

private fun normalizeRowWidths(width: Int, rows: List<List<String>>): List<List<String>> =
    rows.map { row ->
        when {
            row.size == width -> row
            row.size < width -> row + List(width - row.size) { "" }
            else -> row.take(width)
        }
    }
