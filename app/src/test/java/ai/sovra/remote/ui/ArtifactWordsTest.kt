package ai.sovra.remote.ui

import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.LibraryKind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ArtifactWordsTest {
    @Test fun columnsFollowTheSpaceAndTheTextSize() {
        assertEquals(2, galleryColumns(288f, 1f))
        assertEquals(2, galleryColumns(379f, 1f))
        assertEquals(2, galleryColumns(328f, 1.5f))
        assertEquals(1, galleryColumns(328f, 2f))
        assertEquals(1, galleryColumns(379f, 2f))
        assertEquals(1, galleryColumns(220f, 1f))
        assertEquals(1, galleryColumns(0f, 1f))
        assertEquals(2, galleryColumns(560f, 1f))
        assertEquals(4, galleryColumns(750f, 1f))
        assertEquals(6, galleryColumns(1100f, 1f))
        assertEquals(2, galleryColumns(750f, 2f))
        var before = 0
        for (width in 0..2000 step 5) galleryColumns(width.toFloat(), 1f).let { assertTrue(it >= before && (it == 1 || it % 2 == 0)); before = it }
    }

    @Test fun rowsBesideAReaderAndInANarrowPane() {
        assertFalse(showsRows(selected = false, pane = 288f))
        assertTrue(showsRows(selected = true, pane = 360f))
        assertTrue(showsRows(selected = false, pane = 224f))
    }

    @Test fun everyKindHasTheDesktopsTone() {
        fun saved(detail: String) = artifactTone(LibraryKind.Saved, detail)
        assertEquals(ArtifactTone.Violet, saved("Document"))
        assertEquals(ArtifactTone.Violet, saved("Workflow"))
        assertEquals(ArtifactTone.Green, saved("Table"))
        assertEquals(ArtifactTone.Amber, saved("Checklist"))
        assertEquals(ArtifactTone.Pink, saved("Web page"))
        assertEquals(ArtifactTone.Pink, saved("Picture"))
        assertEquals(ArtifactTone.Teal, saved("Note"))
        listOf("Code", "Data", "Diagram", "Screen", "Something new").forEach { assertEquals(ArtifactTone.Neutral, saved(it)) }
        assertEquals(ArtifactTone.Sky, artifactTone(LibraryKind.Meeting, "Meeting"))
        assertEquals(ArtifactTone.Pink, artifactTone(LibraryKind.Recording, "123 KB"))
        listOf(LibraryKind.Note, LibraryKind.File, LibraryKind.Folder).forEach { assertEquals(ArtifactTone.Teal, artifactTone(it, "")) }
    }

    @Test fun tintsStayReadableInBothThemes() {
        fun contrast(a: Color, b: Color): Float {
            val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
            return (high + 0.05f) / (low + 0.05f)
        }
        for (palette in listOf(DarkPalette, LightPalette)) for (tone in ArtifactTone.entries) {
            val tint = palette.artifactTint(tone)
            assertTrue("$tone text", contrast(tint.ink, tint.background) >= 4.5f)
            assertTrue("$tone icon", contrast(tint.icon, tint.background) >= 3f)
        }
    }

    @Test fun previewsShowPlainFirstLines() {
        fun lines(detail: String, text: String) = previewLines(LibraryKind.Saved, detail, "Garden plan", text)
        assertEquals(
            listOf(
                PreviewLine(PreviewLook.Heading, "What to plant first"),
                PreviewLine(PreviewLook.Body, "Start with peas."),
                PreviewLine(PreviewLook.Body, "• Beans"),
            ),
            lines("Document", "# Garden plan\n\n## What to plant first\n\nStart with **peas**.\n\n- Beans"),
        )
        assertEquals(
            listOf(PreviewLine(PreviewLook.Done, "Book the van"), PreviewLine(PreviewLook.ToDo, "Pack")),
            lines("Checklist", "- [x] Book the van\n- [ ] Pack"),
        )
        assertEquals(
            listOf(PreviewLine(PreviewLook.Cells, "Rent, flat", "1,150"), PreviewLine(PreviewLook.Cells, "Food", "420")),
            lines("Table", "\"Rent, flat\",\"1,150\",monthly\nFood,420,weekly\n"),
        )
        assertEquals(listOf(1, 2), lines("Workflow", "Every Friday\n\nAsk me first\n\nThis is a workflow. Open Workflows to run it.").map { it.number })
        assertTrue(lines("Workflow", "{\"steps\":[]}").isEmpty())
        assertEquals("  indented", lines("Code", "if x:\n  indented").last().text)
        assertEquals(PREVIEW_LINES, lines("Code", "a\n".repeat(50)).size)
        assertTrue(lines("Document", "").isEmpty())
    }

    @Test fun previewsNeverShowAPairingLinkOrKindsWithoutUsefulText() {
        val link = "Hello\n" + "x".repeat(5_000) + "SOVRA://remote-control?secret"
        assertTrue(previewLines(LibraryKind.Saved, "Document", "", link).isEmpty())
        listOf(LibraryKind.File, LibraryKind.Folder, LibraryKind.Recording).forEach {
            assertFalse(hasPreview(it, ""))
            assertTrue(previewLines(it, "", "", "Hello").isEmpty())
        }
        listOf("Picture", "Web page", "Website project", "Something new").forEach { assertFalse(hasPreview(LibraryKind.Saved, it)) }
        assertTrue(hasPreview(LibraryKind.Meeting, "Meeting"))
    }

    @Test fun previewsWaitForTheListAndThePerson() {
        assertTrue(previewMayLoad(visible = true, listLoading = false, disabled = false))
        assertFalse(previewMayLoad(visible = false, listLoading = false, disabled = false))
        assertFalse(previewMayLoad(visible = true, listLoading = true, disabled = false))
        assertFalse(previewMayLoad(visible = true, listLoading = false, disabled = true))
    }

    @Test fun fewerPreviewLinesAtLargeText() {
        assertEquals(5, previewLinesShown(0.85f))
        assertEquals(5, previewLinesShown(1f))
        assertEquals(2, previewLinesShown(2f))
        assertEquals(1, previewLinesShown(9f))
    }

    @Test fun captionsSayWhatAndWhen() {
        val now = Instant.parse("2026-12-30T12:00:00Z").toEpochMilli()
        fun at(time: String) = changedWords(Instant.parse(time).toEpochMilli(), now, ZoneOffset.UTC, Locale.US)
        assertEquals("just now", at("2026-12-30T13:00:00Z"))
        assertEquals("2 h ago", at("2026-12-30T10:00:00Z"))
        assertEquals("6 days ago", at("2026-12-24T01:00:00Z"))
        assertEquals("Dec 1, 2026", at("2026-12-01T12:00:00Z"))
        assertNull(changedWords(0, now))
        val item = LibraryItem("a", "Plan", LibraryKind.Saved, now, emptyList(), null, "Document")
        assertEquals("Document · just now", artifactCaption(item, now))
        assertEquals("Recording · Play on computer · 123 KB · just now", artifactCaption(item.copy(kind = LibraryKind.Recording, detail = "123 KB"), now))
        // Their stamp is the project's, so it says nothing about them.
        assertEquals("Note", artifactCaption(item.copy(kind = LibraryKind.Note, detail = "Note"), now))
        assertEquals("Folder", artifactCaption(item.copy(kind = LibraryKind.Folder, detail = "Folder"), now))
    }

    @Test
    fun theWordBesideTheArrowIsThePlaceItGoesBackTo() {
        assertEquals("Artifacts", backWord("Back to artifacts"))
        assertEquals("Kitchen refit", backWord("Back to Kitchen refit"))
    }
}
