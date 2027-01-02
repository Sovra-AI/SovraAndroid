package ai.sovra.remote.ui

import ai.sovra.remote.protocol.Bounds
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.LibraryKind
import ai.sovra.remote.protocol.UiElement
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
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
        assertTrue("what is made is saved work", showsMakes(null, null, LibraryKind.Saved, "", selected = false))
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

    private val otherPage = InspectResult(emptyList(), 0, false, "dark", 100, "r1").copy(chatSession = "s1", activeTab = "Artifacts")
    private val ordinary = otherPage.copy(
        activeTab = "Chat",
        elements = listOf(UiElement("composer", "Message Sovra", "MultilineTextInput", true, null, null, null, null, Bounds(300.0, 700.0, 600.0, 56.0))),
    )
    private val projects = ordinary.copy(chatProject = "kitchen")

    @Test fun aChatIsOrdinaryOnlyWhenItsMessageBoxIsSeen() {
        assertEquals(MakeIn.OpenChat, chatToMakeIn(ordinary))
        assertEquals(MakeIn.NewChat, chatToMakeIn(projects))
        // The session is a project's, and the computer does not say so while it shows another page.
        assertEquals(MakeIn.Unknown, chatToMakeIn(otherPage))
    }

    private suspend fun TestScope.goes(from: InspectResult, chatPage: InspectResult? = null, newChat: InspectResult? = null, wanted: Boolean = true): Pair<Boolean?, List<String>> {
        val looks = MutableStateFlow<InspectResult?>(from)
        val asked = mutableListOf<String>()
        // The look comes a moment after the request was answered, as it does in the app.
        fun then(look: InspectResult?) { backgroundScope.launch { delay(300); if (look != null) looks.value = look } }
        return goToOrdinaryChat(looks, { wanted }, { asked += "page"; then(chatPage); true }, { asked += "new"; then(newChat); true }) to asked
    }

    @Test fun somethingNewIsMadeInTheOrdinaryChatThatIsOpen() = runTest {
        assertEquals(true to emptyList<String>(), goes(ordinary))
        assertEquals("nothing to wait for", 0L, currentTime)
        assertEquals(true to listOf("page"), goes(otherPage, chatPage = ordinary))
    }

    @Test fun aProjectsChatIsLeftAlsoWhenItWasHiddenBehindAnotherPage() = runTest {
        assertEquals(true to listOf("new"), goes(projects, newChat = ordinary))
        assertEquals(true to listOf("page", "new"), goes(otherPage, chatPage = projects, newChat = ordinary))
    }

    @Test fun noWordsWithoutAnOrdinaryChatInView() = runTest {
        assertEquals("the page never came", false to listOf("page"), goes(otherPage))
        assertEquals("the new chat never came", false to listOf("new"), goes(projects))
        assertEquals("the person went on", null to listOf("page"), goes(otherPage, chatPage = projects, wanted = false))
        assertNull("the request failed", goToOrdinaryChat(MutableStateFlow(otherPage), { true }, { false }, { true }))
        assertNull(goToOrdinaryChat(MutableStateFlow(projects), { true }, { true }, { false }))
    }

    @Test fun theListKeepsItsPlaceWhateverStandsOverIt() {
        // At the top, or within the row that makes something new: the top again, with that row.
        for ((line, offset) in listOf(0 to 0, 0 to 90, 1 to 0)) assertEquals(0, listPlace(line, offset, over = 1))
        assertEquals("the top of the rows beside a reader", 0, listPlace(0, 0, over = 0))
        assertEquals(0, firstLine(0, over = 1))
        // Otherwise the same item, with one line more or less above it.
        for (over in 0..2) for (then in 0..2) assertEquals(then + 7, firstLine(listPlace(over + 7, 12, over), then))
        assertEquals("a first item that is partly gone", 1, firstLine(listPlace(0, 12, over = 0), over = 1))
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

    @Test fun aNameGetsASecondLineAtLargeTextAndWithoutAPage() {
        assertEquals(1, titleLines(1f, hasPage = true))
        assertEquals(1, titleLines(1.15f, hasPage = true))
        assertEquals(2, titleLines(2f, hasPage = true))
        assertEquals("no page says the name", 2, titleLines(1f, hasPage = false))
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
        val overMidnight = editedWords(
            Instant.parse("2026-12-29T23:58:00Z").toEpochMilli(), Instant.parse("2026-12-30T00:03:00Z").toEpochMilli(), ZoneOffset.UTC, Locale.US,
        )
        assertEquals("minutes over midnight are minutes", "Edited 5 min ago", overMidnight)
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
