package ai.sovra.remote.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarkdownTest {
    @Test
    fun safeLinkUrlAllowsOnlyHttpAndHttps() {
        assertEquals("https://example.com/path?a=1#frag", safeLinkUrl("  https://example.com/path?a=1#frag  "))
        assertEquals("http://localhost:8080/ok", safeLinkUrl("http://localhost:8080/ok"))
        assertEquals("HTTPS://Example.COM/Docs", safeLinkUrl("HTTPS://Example.COM/Docs"))
        assertEquals("https://en.wikipedia.org/wiki/Rust_(programming_language)", safeLinkUrl("https://en.wikipedia.org/wiki/Rust_(programming_language)"))

        assertNull(safeLinkUrl("javascript:alert(1)"))
        assertNull(safeLinkUrl("JAVASCRIPT:alert(1)"))
        assertNull(safeLinkUrl("file:///etc/passwd"))
        assertNull(safeLinkUrl("data:text/html,<script>alert(1)</script>"))
        assertNull(safeLinkUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(safeLinkUrl("content://ai.sovra.remote/secret"))
        assertNull(safeLinkUrl("vbscript:msgbox(1)"))
        assertNull(safeLinkUrl("/relative/path"))
        assertNull(safeLinkUrl("https://"))
        assertNull(safeLinkUrl("https://:8080/nohost"))
        assertNull(safeLinkUrl("https://example.com/has space"))
        assertNull(safeLinkUrl(""))
    }

    @Test
    fun parseRichInlinePreservesSafeLinksAndStripsUnsafeSchemes() {
        assertEquals(
            listOf(
                RichSpan("Read "),
                RichSpan("docs", url = "https://sovra.ai/docs"),
                RichSpan(" or "),
                RichSpan("blocked"),
                RichSpan(" and "),
                RichSpan("local"),
                RichSpan(" plus "),
                RichSpan("bold", bold = true),
                RichSpan(" and "),
                RichSpan("wiki", url = "https://en.wikipedia.org/wiki/Test_(unit)"),
                RichSpan("."),
            ),
            parseRichInline(
                "Read [docs](https://sovra.ai/docs) or [blocked](javascript:alert(1)) and [local](file:///tmp/a) plus **bold** and [wiki](https://en.wikipedia.org/wiki/Test_(unit)).",
            ),
        )
        assertEquals(
            listOf(RichSpan("[not a link](https://example.com)", code = true)),
            parseRichInline("`[not a link](https://example.com)`"),
        )
    }

    @Test
    fun parseRichBlocksHandlesTaskListsAndNesting() {
        val md = listOf(
            "- [x] Shipped",
            "- [ ] Pending",
            "  * [X] Nested done",
            "  - Nested bullet",
            "    - Deep bullet",
            "1. First",
            "  1. Sub first",
            "  2. Sub second",
            "2. Second",
        ).joinToString("\n")
        assertEquals(
            listOf(
                RichBlock.ListBlock(
                    listOf(
                        MarkdownListItem("Shipped", depth = 0, ordered = false, checked = true),
                        MarkdownListItem("Pending", depth = 0, ordered = false, checked = false),
                        MarkdownListItem("Nested done", depth = 1, ordered = false, checked = true),
                        MarkdownListItem("Nested bullet", depth = 1, ordered = false, checked = null),
                        MarkdownListItem("Deep bullet", depth = 2, ordered = false, checked = null),
                        MarkdownListItem("First", depth = 0, ordered = true, orderIndex = 1),
                        MarkdownListItem("Sub first", depth = 1, ordered = true, orderIndex = 1),
                        MarkdownListItem("Sub second", depth = 1, ordered = true, orderIndex = 2),
                        MarkdownListItem("Second", depth = 0, ordered = true, orderIndex = 2),
                    ),
                ),
            ),
            parseRichBlocks(md),
        )
    }

    @Test
    fun parseRichBlocksHandlesTabIndentationAndDepthClamp() {
        val md = "- Root\n\t- Tab child\n" + " ".repeat(20) + "- Clamped"
        assertEquals(
            listOf(
                RichBlock.ListBlock(
                    listOf(
                        MarkdownListItem("Root", depth = 0),
                        MarkdownListItem("Tab child", depth = 1),
                        MarkdownListItem("Clamped", depth = 6),
                    ),
                ),
            ),
            parseRichBlocks(md),
        )
    }

    @Test
    fun parseRichBlocksHandlesHorizontalRulesWithoutBreakingTables() {
        val md = listOf(
            "Above",
            "",
            "---",
            "",
            "***",
            "",
            "___",
            "",
            "| Col 1 | Col 2 |",
            "| :--- | ---: |",
            "| a | b |",
        ).joinToString("\n")
        assertEquals(
            listOf(
                RichBlock.Paragraph("Above"),
                RichBlock.Rule,
                RichBlock.Rule,
                RichBlock.Rule,
                RichBlock.Table(listOf("Col 1", "Col 2"), listOf(listOf("a", "b"))),
            ),
            parseRichBlocks(md),
        )
    }

    @Test
    fun parseRichBlocksHandlesBalancedCodeFencesAndLanguages() {
        val md = listOf(
            "```kotlin",
            "fun hi() = 1",
            "```",
            "",
            "````markdown",
            "```python",
            "print(1)",
            "```",
            "````",
            "",
            "~~~bash",
            "echo ok",
            "~~~",
            "",
            "```rust",
            "let unclosed = true;",
        ).joinToString("\n")
        assertEquals(
            listOf(
                RichBlock.Code("fun hi() = 1", language = "kotlin"),
                RichBlock.Code("```python\nprint(1)\n```", language = "markdown"),
                RichBlock.Code("echo ok", language = "bash"),
                RichBlock.Code("let unclosed = true;", language = "rust"),
            ),
            parseRichBlocks(md),
        )
    }

    @Test
    fun legacyParsersStayBackwardsCompatible() {
        assertEquals(
            listOf(Block.Code("swift", "let x = 1")),
            parseBlocks("```swift\nlet x = 1\n```"),
        )
        assertEquals(
            listOf(Span("label")),
            parseInline("[label](https://example.com/path)"),
        )
    }
}
