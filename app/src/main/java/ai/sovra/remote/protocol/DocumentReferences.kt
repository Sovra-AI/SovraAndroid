package ai.sovra.remote.protocol

/** Display labels only. Neither a document name nor its line number is a link or a file request. */
data class DocumentReference(val number: Int, val path: String, val lines: String)

data class DocumentAnswer(val body: String, val references: List<DocumentReference>, val note: String?)

private const val HEADING = "\n\n**Document references**\n\n"
private const val NOTE = "These passages were provided to the AI. Check them against the answer."
private val ROW = Regex("""- \[([1-9][0-9]*)] `([^`]+)` · (line ([1-9][0-9]*)|lines ([1-9][0-9]*)–([1-9][0-9]*))""")

/** Only recognise the desktop's complete final section. Leave partial streams and examples as Markdown. */
fun documentAnswer(text: String): DocumentAnswer? {
    val start = text.lastIndexOf(HEADING)
    if (start <= 0) return null
    val body = text.substring(0, start)
    if (body.isBlank() || body.lineSequence().count { it.trimStart().startsWith("```") } % 2 != 0) return null
    val footer = text.substring(start + HEADING.length).trimEnd()
    val note = NOTE.takeIf { footer.endsWith("\n\n$NOTE") }
    val rows = if (note == null) footer else footer.removeSuffix("\n\n$note")
    val references = mutableListOf<DocumentReference>()
    for (row in rows.lineSequence()) {
        val match = ROW.matchEntire(row) ?: return null
        val (number, path, lines, single, first, last) = match.destructured
        val index = number.toIntOrNull() ?: return null
        if (index <= (references.lastOrNull()?.number ?: 0)) return null
        if (path.isBlank() || path.startsWith('/') || ":/" in path || '\\' in path || ".." in path.split('/') ||
            path.any { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }) return null
        if (single.isEmpty() && (first.toUIntOrNull() ?: return null) >= (last.toUIntOrNull() ?: return null)) return null
        if (single.isNotEmpty() && single.toUIntOrNull() == null) return null
        references += DocumentReference(index, path, lines)
    }
    return DocumentAnswer(body, references, note)
}
