package ai.sovra.remote.ui

import ai.sovra.remote.protocol.Bounds
import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.SAVE_NAME
import ai.sovra.remote.protocol.SESSION_NAME
import ai.sovra.remote.protocol.UiElement
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words of Code: on the grounds that only Code puts them on, in both themes, what it calls the computer's own buttons, and the ones that the iPhone says too. */
class CodeLookTest {
    private val themes = listOf(DarkPalette, LightPalette)

    private fun reads(what: String, theme: Palette, ink: Color, ground: Color) {
        val (light, dark) = listOf(ink.compositeOver(ground).luminance(), ground.luminance()).sortedDescending()
        val ratio = (light + 0.05f) / (dark + 0.05f)
        assertTrue("$what, dark ${theme.dark}: $ratio", ratio >= 4.5f)
    }

    @Test
    fun whatNeedsAnOkReads() {
        for (theme in themes) {
            val ground = theme.warningGround
            assertEquals("the conversation does not show through", 1f, ground.alpha, 0f)
            for ((name, ink) in mapOf("text" to theme.text, "secondary" to theme.secondaryText, "link" to theme.link, "warning" to theme.warning, "what was not allowed" to theme.removedText)) {
                reads("$name on a step that asks", theme, ink, ground)
            }
            reads("Don’t allow", theme, theme.text, theme.buttonGround.compositeOver(ground))
        }
    }

    /** A change stands on a card in the conversation and on the page in a step that asks. */
    @Test
    fun aChangeReadsWhereverItStands() {
        for (theme in themes) for ((where, under) in mapOf("card" to theme.surface, "page" to theme.canvas)) {
            reads("an added line on a $where", theme, theme.addedText, theme.addedBackground.compositeOver(under))
            reads("a removed line on a $where", theme, theme.removedText, theme.removedBackground.compositeOver(under))
            for (ink in listOf(theme.addedText, theme.removedText, theme.secondaryText, theme.mutedText)) reads("the line above it on a $where", theme, ink, under)
        }
    }

    /** The command is what a press at the computer runs. The helper is asked from here, and it may do something else. */
    @Test
    fun runIsNamedWithoutItsCommand() {
        for ((label, name) in mapOf("Run" to "Run the project", "Run (npm run dev)" to "Run the project", "Build & run (cargo run)" to "Build & run the project")) {
            val button = UiElement("run", "$label this project", "Button", true, null, null, null, null, Bounds(0.0, 0.0, 60.0, 36.0))
            assertEquals(name, runName(CodeAnswer(label, button)))
        }
    }

    /** The iPhone says each of these with the same words. */
    @Test
    fun bothPhonesSayTheSame() {
        for ((words, said) in listOf(
            "Where this project runs" to WHERE_IT_RUNS,
            "Opening where this project runs on your computer…" to OPENING_WHERE,
            "Open it" to OPEN_WHERE,
            "Board name" to BOARD_NAME,
            "Set the address" to SET_ADDRESS,
            "Rename session" to RENAME_SESSION,
            "Session name" to SESSION_NAME,
            "Save name" to SAVE_NAME,
            "Opens the rename field on your computer and saves this name." to RENAME_THERE,
            "Find a project" to FIND_PROJECT,
            "Working" to PROJECT_WORKS,
            "Show the projects" to SHOW_PROJECTS,
            "Remove Shop from the list?" to removeProject("Shop"),
            "It leaves your projects list on the computer. Its files stay there." to REMOVED_PROJECT,
            "How much may it do without asking?" to HOW_MUCH,
            "Sovra will stop asking about this kind of step in this project." to ALWAYS_ALLOWS,
            "The helper can change files without asking in this session. Commands still need your OK." to ALLOWS_EDITS,
            "No changed files to review." to NO_CHANGED_FILES,
            "A Git review is open on your computer. Finish or close it there." to GIT_REVIEW_THERE,
            "The whole history of saves and branches shows on your computer. The search and the filters here change what it shows there." to GIT_HISTORY_THERE,
            "Open it" to OPEN_RESULT,
            "More results" to MORE_RESULTS,
            "To start it, tap + in the message box, then “Run the project”. The helper starts it and asks first if it has to." to howToStart("Run the project"),
            "You can read here. Type commands on your computer." to READ_ONLY,
            "Changed by the helper" to CHANGED_BY_HELPER,
        )) assertEquals(words, said)
    }
}
