package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.CodeFixtures
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.desktopAddress
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Real window, shell, software keyboard and rotation; only the desktop is a fixture. */
class AdaptiveKeyboardTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun codeDraftAndStopStayAboveTheKeyboardThroughRotation() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("mcpKeyboard") == "true")
        val activity = compose.activity
        val name = "adaptive-keyboard-${UUID.randomUUID()}"
        val context = object : ContextWrapper(activity) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val control = File(activity.filesDir, "adaptive-keyboard").apply { deleteRecursively(); mkdirs() }
        val desktop = FakeDesktop().apply { paired = true; show(CodeFixtures.observed(CodeFixtures.APPROVAL)) }
        lateinit var store: RemoteStore
        compose.runOnUiThread {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val storage = Storage(context)
            assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Keyboard test", 1)))
            store = RemoteStore(storage) { desktop.transport() }
            activity.setContent {
                SovraTheme(Appearance.Light) {
                    RemoteScreen(store, onSettings = {}, onUnpaired = {}, startTab = Tab.Code)
                }
            }
        }
        fun imeTop(): Int {
            var top = 0
            compose.runOnUiThread {
                val root = activity.window.decorView
                val insets = ViewCompat.getRootWindowInsets(root)
                val height = insets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
                top = if (insets?.isVisible(WindowInsetsCompat.Type.ime()) == true && height > 0)
                    root.height - height else 0
            }
            return top
        }
        try {
            compose.waitUntil(15_000) { store.state.value.snapshot != null && activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
            File(control, "ready").writeText("")
            compose.waitUntil(60_000) { File(control, "typed").exists() }
            for ((stage, orientation) in listOf(
                "portrait" to ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                "landscape" to ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                "review-request" to ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                "landscape-again" to ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                "portrait-again" to ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                "keyboard-hidden" to ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            )) {
                compose.runOnUiThread { activity.requestedOrientation = orientation }
                val expected = if (orientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
                compose.waitUntil(15_000) { activity.resources.configuration.orientation == expected }
                File(control, "$stage-ready").writeText("")
                compose.waitUntil(60_000) { File(control, "$stage-go").exists() }
                val hidden = stage == "review-request" || stage == "keyboard-hidden"
                compose.waitUntil(15_000) { if (hidden) imeTop() == 0 else imeTop() > 0 }
                val settling = SystemClock.elapsedRealtime()
                compose.waitUntil(5_000) { SystemClock.elapsedRealtime() - settling >= 1_000 }
                compose.waitForIdle()
                val editor = compose.onNodeWithContentDescription("Request for the coding helper")
                val stop = compose.onNodeWithContentDescription("Stop the helper").fetchSemanticsNode().boundsInWindow
                val field = editor.fetchSemanticsNode().boundsInWindow
                var top = imeTop()
                if (hidden) compose.runOnUiThread {
                    val root = activity.window.decorView
                    top = root.height - (ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.systemBars())?.bottom ?: 0)
                }
                val minimum = 44 * activity.resources.displayMetrics.density
                File(control, "$stage.json").writeText("""{"keyboard_top":$top,"composer_top":${field.top},"composer_bottom":${field.bottom},"window_width":${activity.window.decorView.width},"stop_bottom":${stop.bottom},"stop_height":${stop.height},"minimum_target":$minimum,"font_scale":${activity.resources.configuration.fontScale}}""")
                File(control, stage).writeText("")
                compose.waitUntil(60_000) { File(control, "$stage-inspected").exists() }
                assertSame("Rotation must retain the Activity", activity, compose.activity)
                editor.assertTextEquals("Keep this unfinished code request")
                assertTrue("$stage: composer must remain above keyboard ($field, keyboard $top)", field.height > 0 && field.top >= 0 && field.bottom <= top + 1)
                assertTrue("$stage: Stop must remain fully reachable ($stop, keyboard $top)", stop.top >= 0 && stop.bottom <= top + 1 && stop.height >= minimum - 1 && stop.width >= minimum - 1)
                val layouts = mutableListOf<TextLayoutResult>()
                editor.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertTrue("The draft must have a real text layout", layouts.isNotEmpty())
                // Longer drafts may scroll; at least one complete line must remain readable.
                val lineHeight = layouts.single().getLineBottom(0) - layouts.single().getLineTop(0)
                assertTrue("$stage: the draft must show a complete line", field.height + 1 >= lineHeight)
                assertTrue(
                    "$stage: Hide keyboard button must not be shown",
                    compose.onAllNodesWithContentDescription("Hide keyboard").fetchSemanticsNodes().isEmpty(),
                )
                if (stage == "review-request") {
                    for (label in listOf("Allow", "Don’t allow", "More choices")) {
                        val choice = compose.onNodeWithText(label).fetchSemanticsNode().boundsInWindow
                        assertTrue("$label must be fully reachable after scrolling", choice.top >= 0 && choice.bottom <= stop.top && choice.height >= minimum - 1)
                    }
                } else if (!hidden && expected == Configuration.ORIENTATION_LANDSCAPE) {
                    val bounds = compose.onNodeWithText("Review request").fetchSemanticsNode().boundsInWindow
                    assertTrue("$stage: keyboard recovery must remain fully reachable", bounds.top >= 0 && bounds.bottom <= top + 1 && bounds.height >= minimum - 1)
                }
                assertTrue("Rotation must not send the draft or approve anything", desktop.delivered.isEmpty())
            }
        } finally {
            compose.runOnUiThread { activity.setContent {}; store.stopLive() }
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
            control.deleteRecursively()
        }
    }
}
