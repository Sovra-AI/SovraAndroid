package ai.sovra.remote.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The More sheet's groups, from real observations of the computer's More panel. */
class CodeMoreTest {
    private var serial = 0

    private fun added(label: String, role: String?, y: Double, x: Double = 882.0, width: Double = 200.0, height: Double = 30.0, expanded: Boolean? = null, disabled: Boolean? = null) =
        // What is below Sovra's window (y 794 in these observations) is reported as not visible.
        UiElement("added${++serial}", label, role, y + height <= 794.0, disabled, null, null, expanded, Bounds(x, y, width, height))

    /** A real observation with more elements, some labels changed and some removed. */
    private fun observedWith(name: String, adding: List<UiElement> = emptyList(), relabel: Map<String, String> = emptyMap(), removing: Set<String> = emptySet()): InspectResult {
        val view = CodeFixtures.observed(name)
        val elements = view.elements.filter { it.label !in removing }.map { element -> relabel[element.label]?.let { element.copy(label = it) } ?: element }
        return view.copy(elements = elements + adding, total = elements.size + adding.size)
    }

    private fun more(view: InspectResult) = codeMore(view, checkNotNull(codeScreen(view)?.more))

    private fun List<MoreItem>.settings() = filterIsInstance<MoreItem.Setting>().map { it.name to it.value }
    private fun List<MoreItem>.buttons() = filterIsInstance<MoreItem.Button>().map { it.label }

    @Test
    fun groupsTheOlderPanelIntoTheSameSheet() {
        val sheet = more(CodeFixtures.observed(CodeFixtures.MORE_OLDER))
        assertNotNull(sheet.rename)
        assertEquals("Archive", sheet.archive?.label)
        // The everyday four, in the shared words, in order. An older computer names how much it
        // asks only on the button under the message box: the row reads it from there.
        assertEquals(
            listOf(ROW_WHO to "Sovra", ROW_MODEL to SAME_AS_CHAT, ROW_THINKS to "Think a little", ROW_ASKS to "Edits allowed"),
            sheet.how.settings(),
        )
        val asks = sheet.how.filterIsInstance<MoreItem.Setting>().single { it.asks }
        assertNull("an older computer has no picker of its own for it", asks.element)
        assertTrue(sheet.how.filterIsInstance<MoreItem.Setting>().single { it.name == ROW_MODEL }.model)
        // The lone model button goes: the Model row opens the same list.
        assertTrue(sheet.how.buttons().toString(), CHANGE_CODE_MODEL !in sheet.how.buttons() + sheet.advanced.buttons())
        // Everything else is still there, under Advanced.
        assertEquals(listOf(ROW_STYLE to "Project default", ROW_LANGUAGE to "Let the helper decide"), sheet.advanced.settings())
        assertTrue(
            sheet.advanced.buttons().toString(),
            sheet.advanced.buttons().containsAll(
                listOf(
                    "Terminal: your own shell in the project folder", "Review changes: every file that differs from the last commit",
                    "Instructions · 0", "Show thinking", "Copy draft",
                ),
            ),
        )
        // Setting up a model belongs with the model.
        assertTrue(sheet.how.buttons().contains("Set up a model"))
        // No section title, close button or Archive is offered twice.
        val everything = (sheet.how + sheet.saving + sheet.advanced)
        assertTrue(everything.toString(), everything.none { it is MoreItem.Note && it.text in setOf("Helper", "Conversation", "Git") })
        assertTrue(everything.buttons().none { it == "Archive" || it == "Rename" || it == "Close More" })
    }

    @Test
    fun readsHowMuchItAsksFromTheComputersWordsInMore() {
        val view = observedWith(CodeFixtures.MORE_OLDER, listOf(added("$ROW_ASKS: Plan only", "Note", 700.0)))
        val asks = more(view).how.filterIsInstance<MoreItem.Setting>().single { it.asks }
        assertEquals("Plan only", asks.value)
    }

    @Test
    fun withNothingSaidAboutAskingThereIsNoEmptyRow() {
        val view = CodeFixtures.observed(CodeFixtures.MORE_OLDER)
        val sheet = codeMore(view, checkNotNull(codeScreen(view)?.more), mode = null)
        assertTrue(sheet.how.none { it is MoreItem.Setting && it.asks })
    }

    @Test
    fun saysGitInPlainWordsAndKeepsTheRestUnderAdvanced() {
        val view = observedWith(
            CodeFixtures.MORE_OLDER,
            listOf(
                added("Git", "Heading", 770.0, height = 20.0),
                added("Branch main", "Status", 795.0, width = 100.0),
                added("3 changed", "Button", 795.0, x = 1000.0, width = 90.0),
                added("Commit…", "Button", 835.0, width = 90.0),
                added("Branch…", "Button", 835.0, x = 980.0, width = 90.0),
                added("New worktree…", "Button", 835.0, x = 1080.0, width = 90.0),
                added("Refresh git status", "Button", 835.0, x = 1180.0, width = 30.0),
            ),
            // This observation already has a (hidden) Git heading further down.
            removing = setOf("Git"),
        )
        val sheet = more(view)
        assertEquals("3 changed", sheet.savingStatus)
        assertNotNull(sheet.savingFiles)
        // An older computer's Branch… changes the branch: it goes under Advanced, with refresh.
        assertEquals(listOf(SAVE_CHECKPOINT), sheet.saving.buttons())
        // Each still presses the computer's own button.
        assertEquals("Commit…", sheet.saving.filterIsInstance<MoreItem.Button>().first().element.label)
        assertTrue(sheet.advanced.buttons().toString(), sheet.advanced.buttons().containsAll(listOf(CHANGE_BRANCH, "New worktree…", CHECK_AGAIN)))
        assertEquals("Branch…", sheet.advanced.filterIsInstance<MoreItem.Button>().single { it.label == CHANGE_BRANCH }.element.label)
        assertEquals("Refresh git status", sheet.advanced.filterIsInstance<MoreItem.Button>().single { it.label == CHECK_AGAIN }.element.label)
        // The branch name sits directly above the branch's own buttons.
        val at = sheet.advanced.indexOfFirst { it is MoreItem.Note && it.text == "Branch main" }
        assertTrue(sheet.advanced.toString(), at >= 0)
        assertEquals(CHANGE_BRANCH, (sheet.advanced[at + 1] as MoreItem.Button).label)
    }

    @Test
    fun anOlderComputersCommitLineSaysCheckpointSaved() {
        val view = observedWith(
            CodeFixtures.MORE_OLDER,
            listOf(added("Git", "Heading", 770.0, height = 20.0), added("Committed 1a2b3c4", "Status", 795.0, width = 200.0)),
            removing = setOf("Git"),
        )
        val sheet = more(view)
        assertTrue(sheet.saving.toString(), sheet.saving.any { it is MoreItem.Note && it.text == "Checkpoint saved (1a2b3c4)" })
    }

    /** The computer's new More panel with Advanced closed, as it really sends it. */
    @Test
    fun followsTheNewPanelWithAdvancedClosed() {
        val view = CodeFixtures.observed(CodeFixtures.MORE)
        val sheet = more(view)
        assertEquals("Project folder\n/Users/sam/Projects/garden-site", sheet.folder)
        val worktree = "Own copy · feature/login\nGoal · Login\nWorktree · /code/login\nFolder · /code/login/server"
        val copy = view.copy(elements = view.elements.map {
            if (it.label == sheet.folder) it.copy(label = worktree) else it
        })
        assertEquals(worktree, more(copy).folder)
        assertNotNull(sheet.rename)
        assertEquals(ARCHIVE_SESSION, sheet.archive?.label)
        assertEquals(
            listOf(ROW_WHO to "Sovra", ROW_MODEL to "Same as chat", ROW_THINKS to "Think a little", ROW_ASKS to "Edits allowed"),
            sheet.how.settings(),
        )
        // How much it asks is the computer's own picker now.
        assertNotNull(sheet.how.filterIsInstance<MoreItem.Setting>().single { it.asks }.element)
        assertTrue(sheet.how.filterIsInstance<MoreItem.Setting>().single { it.name == ROW_MODEL }.model)
        assertEquals(listOf("Set up a model"), sheet.how.buttons())
        // Change the Code model is not a row of its own: the Model row presses it to open the list.
        assertTrue(CHANGE_CODE_MODEL !in sheet.how.buttons() + sheet.saving.buttons() + sheet.advanced.buttons())
        assertNotNull(codeModelChoices(view.elements)?.opener)
        assertEquals("Checking whether your work is saved…", sheet.savingStatus)
        assertNull(sheet.savingFiles)
        assertTrue("said once", sheet.saving.none { it is MoreItem.Note })
        // Advanced is closed: the computer says so with `checked`, and sends nothing under it.
        assertEquals(MORE_ADVANCED, sheet.advancedToggle?.label)
        assertEquals(false, sheet.advancedToggle?.checked)
        assertEquals(emptyList<MoreItem>(), sheet.advanced)
        // No section title, the window's corner or Archive is offered as a row.
        val everything = sheet.how + sheet.saving + sheet.advanced
        assertTrue(everything.toString(), everything.none { it is MoreItem.Note })
        assertTrue(everything.buttons().none { it in setOf(ARCHIVE_SESSION, "Rename", "Close More", MORE_ADVANCED, "Sovra") })
    }

    /** The same panel after pressing Advanced: what is under it, in order. */
    @Test
    fun followsTheNewPanelWithAdvancedOpen() {
        val sheet = more(CodeFixtures.observed(CodeFixtures.MORE_ADVANCED))
        assertEquals(true, sheet.advancedToggle?.checked)
        assertEquals(listOf(ROW_STYLE to "Project default", ROW_LANGUAGE to "Let the helper decide"), sheet.advanced.settings())
        assertEquals(listOf("Instructions · 0", "Copy draft"), sheet.advanced.buttons())
        assertEquals(listOf("Show thinking" to false), sheet.advanced.filterIsInstance<MoreItem.Toggle>().map { it.element.label to it.on })
        // Read even below Sovra's window, and the window's own corner is not taken for one of them.
        assertEquals(
            listOf("Helper style: Project default", "Language for new code: Let the helper decide", "Instructions · 0", "Show thinking", "Copy draft"),
            sheet.advanced.map {
                when (it) {
                    is MoreItem.Setting -> it.element?.label
                    is MoreItem.Button -> it.element.label
                    is MoreItem.Toggle -> it.element.label
                    else -> it.toString()
                }
            },
        )
        // Opening Advanced changes nothing above it.
        assertEquals(more(CodeFixtures.observed(CodeFixtures.MORE)).how.settings(), sheet.how.settings())
        assertEquals(ARCHIVE_SESSION, sheet.archive?.label)
    }

    @Test
    fun followsTheNewerPanelsOwnSectionsAndPickers() {
        val view = observedWith(
            CodeFixtures.MORE_OLDER,
            listOf(
                added("$ROW_ASKS: Ask first", "ComboBox", 700.0, width = 381.0, height = 36.0),
                added("Plan only from its next step", "Status", 740.0, width = 300.0, height = 18.0),
                added(MORE_ADVANCED, "Button", 780.0, width = 381.0, expanded = false),
                added("Archive this agent", "Button", 830.0, width = 200.0),
            ),
            relabel = mapOf(
                "Helper" to MORE_HOW,
                "How much the helper thinks: Think a little" to "How much it thinks: Think a little",
                "Archive" to "Copy draft",
            ),
            // The newer panel has no Conversation section.
            removing = setOf("Conversation"),
        )
        val sheet = more(view)
        val asks = sheet.how.filterIsInstance<MoreItem.Setting>().single { it.asks }
        assertEquals("Ask first", asks.value)
        assertNotNull("the computer's own picker", asks.element)
        assertEquals("said under its row", "Plan only from its next step", asks.caption)
        assertTrue(sheet.how.none { it is MoreItem.Note && it.text == "Plan only from its next step" })
        assertEquals(ROW_THINKS, sheet.how.filterIsInstance<MoreItem.Setting>()[2].name)
        assertEquals(MORE_ADVANCED, sheet.advancedToggle?.label)
        assertEquals(false, sheet.advancedToggle?.expanded)
        assertNotEquals("closed until pressed", true, sheet.advancedToggle?.checked)
        assertEquals("Archive this agent", sheet.archive?.label)
    }

    @Test
    fun readsTheNewerSavingWordsAndShowThinkingAsASwitch() {
        val changed = observedWith(
            CodeFixtures.MORE_OLDER,
            listOf(
                added(MORE_SAVING, "Heading", 640.0, height = 20.0),
                added("3 files changed since the last save. Show which", "Button", 662.0, width = 300.0),
                added(SAVE_CHECKPOINT, "Button", 700.0, width = 150.0),
                added(TRY_SEPARATELY, "Button", 700.0, x = 1040.0, width = 200.0),
            ),
            removing = setOf("Conversation", "Set up a model", "Instructions · 0"),
        ).let { view -> view.copy(elements = view.elements.map { if (it.label == "Show thinking") it.copy(checked = true) else it }) }
        val sheet = more(changed)
        assertEquals("3 files changed since the last save", sheet.savingStatus)
        assertNotNull("pressing it shows which files", sheet.savingFiles)
        assertEquals(listOf(SAVE_CHECKPOINT, TRY_SEPARATELY), sheet.saving.buttons())
        val older = changed.copy(elements = changed.elements.map {
            if (it.label == TRY_SEPARATELY) it.copy(label = "Try something separately…") else it
        })
        assertEquals(sheet.saving.buttons(), more(older).saving.buttons())
        assertEquals(listOf(true), sheet.advanced.filterIsInstance<MoreItem.Toggle>().map { it.on })

        val saved = observedWith(
            CodeFixtures.MORE_OLDER,
            listOf(added(MORE_SAVING, "Heading", 640.0, height = 20.0), added("All saved", "Status", 662.0, width = 300.0)),
        )
        assertEquals("All saved", more(saved).savingStatus)
        assertNull(more(saved).savingFiles)
    }

    @Test
    fun aSettingThatWaitsShowsItsCaptionUnderItsRowAndStopAndSwitchStays() {
        val waits = "Grok is working. You can switch when it finishes this step."
        val view = observedWith(
            CodeFixtures.MORE_OLDER,
            listOf(
                added(waits, "Status", 401.0, width = 300.0, height = 20.0),
                added("Stop Grok now and choose who does the coding", "Button", 401.0, x = 1190.0, width = 70.0, height = 20.0),
                added("Think hard from its next step", "Status", 529.0, width = 300.0, height = 20.0),
            ),
            relabel = mapOf("Who does the coding: Sovra" to "Who does the coding: Grok. $waits"),
        )
        val sheet = more(view)
        val rows = sheet.how.filterIsInstance<MoreItem.Setting>()
        assertEquals(ROW_WHO to "Grok", rows.first().let { it.name to it.value })
        assertEquals(waits, rows.first().caption)
        assertEquals("Think hard from its next step", rows.single { it.name == ROW_THINKS }.caption)
        // Said once: not again as a loose line.
        assertTrue(sheet.how.none { it is MoreItem.Note && (it.text == waits || it.text == "Think hard from its next step") })
        assertTrue(sheet.how.buttons().contains("Stop Grok now and choose who does the coding"))
    }

    @Test
    fun anotherHelpersOwnChoicesStayWithWhoDoesTheCoding() {
        val view = observedWith(
            CodeFixtures.MORE_OLDER,
            relabel = mapOf(
                "Who does the coding: Sovra" to "Who does the coding: Grok",
                "Code session model: Use the chat model" to "Model: Grok 4.7",
                "How much the helper thinks: Think a little" to "Reasoning Effort: High",
            ),
        )
        val rows = more(view).how.filterIsInstance<MoreItem.Setting>()
        assertEquals(listOf(ROW_WHO, ROW_MODEL, "Reasoning Effort", ROW_ASKS), rows.map { it.name })
        assertFalse("another helper's model is its own picker", rows[1].model)
    }

    @Test
    fun theHeaderSaysTheNameAndTheFolder() {
        val named = observedWith(
            CodeFixtures.MORE_OLDER,
            listOf(added("Garden club site", "Heading", 100.0, width = 250.0, height = 22.0), added("~/Projects/garden", null, 124.0, width = 250.0, height = 16.0)),
        )
        assertEquals("Garden club site" to "~/Projects/garden", more(named).let { it.name to it.folder })
        // With only the folder said, it is never taken for the name.
        val folderOnly = observedWith(CodeFixtures.MORE_OLDER, listOf(added("~/Projects/garden", null, 124.0, width = 250.0, height = 16.0)))
        assertEquals(null to "~/Projects/garden", more(folderOnly).let { it.name to it.folder })
    }

    @Test
    fun renamingShowsTheNameBoxWithItsButtons() {
        val view = observedWith(
            CodeFixtures.MORE_OLDER,
            listOf(
                added("Session name", "TextInput", 150.0, width = 381.0, height = 30.0),
                added("Save name", "Button", 186.0, width = 100.0, height = 30.0),
                added("Cancel", "Button", 186.0, x = 1000.0, width = 100.0, height = 30.0),
            ),
            removing = setOf("Terminal: your own shell in the project folder", "Review changes: every file that differs from the last commit", "Archive"),
        )
        val sheet = more(view)
        assertEquals(listOf("Session name", "Save name", "Cancel"), sheet.renaming.map {
            when (it) {
                is MoreItem.Field -> it.element.label
                is MoreItem.Button -> it.label
                else -> null
            }
        })
        assertNull(sheet.archive)
    }
}
