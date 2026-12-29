package ai.sovra.remote.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TableParserTest {
    @Test
    fun parsesQuotedCsvWithEscapesAndNewlines() {
        val csv = "Name,Note,Amount\n\"Alice, Jr.\",\"Said \"\"hi\"\"\",10.5\nBob,\"Line 1\nLine 2\",20"
        val table = parseTable(csv, fileName = "ledger.csv")
        assertEquals(listOf("Name", "Note", "Amount"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("Alice, Jr.", "Said \"hi\"", "10.5"), table.rows[0])
        assertEquals(listOf("Bob", "Line 1\nLine 2", "20"), table.rows[1])
        assertFalse(table.truncatedRows)
        assertFalse(table.truncatedColumns)
    }

    @Test
    fun parsesTsvAndMarkdownTables() {
        val tsv = "ColA\tColB\n1\t2\n3\t4"
        val parsedTsv = parseTable(tsv, fileName = "grid.tsv")
        assertEquals(listOf("ColA", "ColB"), parsedTsv.headers)
        assertEquals(listOf(listOf("1", "2"), listOf("3", "4")), parsedTsv.rows)

        val md = """
            | Item | Count |
            | --- | ---: |
            | Apples | 3 |
            | Pears | 5 |
        """.trimIndent()
        val parsedMd = parseTable(md, fileName = "fruit.md")
        assertEquals(listOf("Item", "Count"), parsedMd.headers)
        assertEquals(listOf(listOf("Apples", "3"), listOf("Pears", "5")), parsedMd.rows)
    }

    @Test
    fun enforcesRowAndColumnBounds() {
        val header = (1..10).joinToString(",") { "C$it" }
        val rows = (1..20).joinToString("\n") { r -> (1..10).joinToString(",") { c -> "R${r}C$c" } }
        val table = parseTable("$header\n$rows", fileName = "big.csv", maxRows = 5, maxCols = 4)
        assertEquals(4, table.headers.size)
        assertEquals(5, table.rows.size)
        assertTrue(table.truncatedRows)
        assertTrue(table.truncatedColumns)
    }

    @Test
    fun handlesEmptyInputGracefully() {
        val table = parseTable("   \n  ", fileName = "empty.csv")
        assertTrue(table.isEmpty)
    }
}
