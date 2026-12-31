package ai.sovra.remote.ui

import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.LibraryKind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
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

    @Test fun aHeadingThatRepeatsTheTitleIsLeftOut() {
        assertEquals("\nDay one.", withoutTitle("# Order of work\n\nDay one.", "Order of work"))
        assertEquals("Day one.", withoutTitle("\n## **order** of work ##\r\nDay one.", "Order of work "))
        for (kept in listOf("# Other\nDay one.", "Order of work\nDay one.", "Day one.\n# Order of work", "#Order of work\nDay", "# Order of work", "# Order of work\n\n", "")) {
            assertEquals(kept, withoutTitle(kept, "Order of work"))
        }
    }

    @Test fun rowsBesideAReaderAndInANarrowPane() {
        assertFalse(showsRows(selected = false, pane = 288f))
        assertTrue(showsRows(selected = true, pane = 360f))
        assertTrue(showsRows(selected = false, pane = 224f))
    }

    @Test fun pagesAndWhatMakesSomethingNewReadInBothThemes() {
        fun contrast(a: Color, b: Color): Float {
            val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
            return (high + 0.05f) / (low + 0.05f)
        }
        for (palette in listOf(DarkPalette, LightPalette)) {
            for (page in listOf(palette.paper, palette.darkPage)) {
                assertTrue("words, dark ${palette.dark}", contrast(page.ink, page.ground) >= 4.5f)
                // A step's number and a ticked line are words too.
                assertTrue("quiet words, dark ${palette.dark}", contrast(page.quiet, page.ground) >= 4.5f)
                assertEquals("opaque", 1f, page.ground.alpha, 0f)
                assertNotEquals("told from its frame", palette.artifactGround, page.ground)
            }
            assertTrue("a row's icon, dark ${palette.dark}", contrast(palette.artifactSign, palette.artifactGround) >= 4.5f)
            assertNotEquals("told from the page", palette.canvas, palette.artifactGround)
            for (make in Make.entries) palette.makeTone(make).let { assertTrue("$make, dark ${palette.dark}", contrast(it.ink, it.fill) >= 4.5f) }
            assertEquals("each its own colour", Make.entries.size, Make.entries.map { palette.makeTone(it).fill }.distinct().size)
        }
    }

    /** The computer's own words for the same presses. */
    @Test fun somethingNewStartsASentence() {
        assertEquals(
            listOf(
                "Write a document about ", "Make a checklist for ", "Make a table of ", "Make a web page for ",
                "Draw a picture of ", "Draw a diagram of ", "Write a program that ", "",
            ),
            Make.entries.map { it.words },
        )
        assertEquals("only opening a chat", listOf(Make.Other), Make.entries.filter { it.words.isEmpty() })
    }

    @Test fun somethingNewStandsOnlyOverTheWholeLibrary() {
        assertTrue(showsMakes(null, null, null, " ", selected = false))
        assertFalse(showsMakes("kitchen", null, null, "", selected = false))
        assertFalse(showsMakes(null, "kitchen", null, "", selected = false))
        assertFalse(showsMakes(null, null, LibraryKind.Note, "", selected = false))
        assertFalse(showsMakes(null, null, null, "tax", selected = false))
        assertFalse(showsMakes(null, null, null, "", selected = true))
    }

    @Test fun whatMakesSomethingNewFitsOrScrolls() {
        assertFalse(makesFit(379f, 1f, 8f))
        assertTrue(makesFit(728f, 1f, 8f))
        assertFalse(makesFit(728f, 2f, 8f))
        assertTrue("room to press", makeWidth(0.85f) >= 48f)
        assertTrue(makeWidth(2f) > makeWidth(1f))
    }

    @Test fun typedWordsAreNeverReplacedWithoutAsking() {
        val words = Make.Table.words
        assertEquals(Beginning.Fill, beginning("", null, words))
        assertEquals("an untouched beginning gives way", Beginning.Fill, beginning(Make.Document.words, Make.Document.words, words))
        assertEquals(Beginning.Ask, beginning("My own words", null, words))
        assertEquals(Beginning.Ask, beginning(Make.Document.words + "bees", Make.Document.words, words))
        assertEquals(Beginning.Stays, beginning(words, null, words))
    }

    @Test fun theWordsWaitForTheNewChat() {
        val empty = InspectResult(emptyList(), 0, false, "dark", 100, "r1")
        assertTrue(isNewChat("old", empty.copy(chatSession = "new")))
        assertTrue("an empty chat is as good as new", isNewChat("old", empty.copy(chatSession = "old")))
        assertFalse(isNewChat("old", empty.copy(chatSession = "new", chatProject = "kitchen")))
    }

    /** The first look after the press may still show the empty chat from before it. */
    @Test fun wordsNeverGoIntoTheChatThatIsLeaving() = runTest {
        val old = InspectResult(emptyList(), 0, false, "dark", 100, "r1").copy(chatSession = "old")
        val looks = MutableStateFlow<InspectResult?>(old)
        val shows = async { newChatShows("old", looks) }
        advanceTimeBy(1_000)
        assertFalse(shows.isCompleted)
        looks.value = old.copy(chatSession = "new")
        assertTrue(shows.await())
        assertEquals("sent on by the look, not by a wait", 1_000L, currentTime)
        assertTrue("the computer keeps an empty chat", newChatShows("old", MutableStateFlow(old)))
        assertFalse(newChatShows("old", MutableStateFlow(old.copy(chatProject = "kitchen"))))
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

    @Test fun aNameGetsASecondLineAtLargeText() {
        assertEquals(1, titleLines(1f))
        assertEquals(1, titleLines(1.15f))
        assertEquals(2, titleLines(2f))
    }

    @Test fun aTileSaysWhenAndWhere() {
        // A Wednesday.
        val now = Instant.parse("2026-12-30T12:00:00Z").toEpochMilli()
        fun at(time: String) = editedWords(Instant.parse(time).toEpochMilli(), now, ZoneOffset.UTC, Locale.US)
        assertEquals("Edited just now", at("2026-12-30T13:00:00Z"))
        assertEquals("Edited 5 min ago", at("2026-12-30T11:55:00Z"))
        assertEquals("Edited 1 hour ago", at("2026-12-30T10:30:00Z"))
        assertEquals("Edited 2 hours ago", at("2026-12-30T10:00:00Z"))
        assertEquals("Edited yesterday", at("2026-12-29T23:50:00Z"))
        assertEquals("Edited Monday", at("2026-12-28T08:00:00Z"))
        assertEquals("Edited Dec 23, 2026", at("2026-12-23T12:00:00Z"))
        assertNull(editedWords(0, now))
        val item = LibraryItem("a", "Plan", LibraryKind.Saved, now, emptyList(), null, "Document")
        fun says(item: LibraryItem, vararg places: String) = tileCaption(item, places.toList(), now, ZoneOffset.UTC, Locale.US)
        assertEquals("Edited just now · Kitchen", says(item, "Kitchen"))
        assertEquals("Edited just now · Kitchen +2", says(item, "Kitchen", "Trips", "Home"))
        assertEquals("Document", says(item.copy(updated = 0)))
        assertEquals("Play on computer · Kitchen", says(item.copy(kind = LibraryKind.Recording, detail = "123 KB"), "Kitchen"))
        // Their stamp is the project's, so it says nothing about them.
        assertEquals("Note · Kitchen", says(item.copy(kind = LibraryKind.Note, detail = "Note"), "Kitchen"))
        assertEquals("Folder", says(item.copy(kind = LibraryKind.Folder, detail = "Folder")))
    }

    @Test fun codeLiesOnADarkPage() {
        assertTrue(readsAsCode(LibraryKind.Saved, "Code") && readsAsCode(LibraryKind.Saved, "Data"))
        assertFalse(readsAsCode(LibraryKind.Saved, "Document") || readsAsCode(LibraryKind.Note, "Code"))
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
