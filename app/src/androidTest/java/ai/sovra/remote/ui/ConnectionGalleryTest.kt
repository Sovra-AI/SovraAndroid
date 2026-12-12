package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.ConnectionProgress
import ai.sovra.remote.data.ConnectionView
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.describeConnection
import ai.sovra.remote.data.describeProblem
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

private class State(val name: String, val view: ConnectionView, val phase: Phase, val banner: Boolean = false)

/**
 * Every state of the connection, saved as a PNG in both appearances, so its look is reviewed
 * without having to break a real connection in each way. Runs only when asked, like
 * `ScreenGalleryTest`: `-e gallery connection`.
 */
@RunWith(AndroidJUnit4::class)
class ConnectionGalleryTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun capturesEveryConnectionState() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("gallery") in setOf("true", "connection"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val out = File(context.getExternalFilesDir(null), "gallery").apply { mkdirs() }

        fun progress(step: ConnectionProgress.Step, attempt: Int = 1, retryAt: Long? = null) = ConnectionProgress(step, attempt, 0, retryAt)
        val slow = "Your computer took too long to answer."
        val connecting = describeConnection(progress(ConnectionProgress.Step.Reaching), "Studio Mac", 2000, null)
        val cannotReach = describeConnection(progress(ConnectionProgress.Step.Waiting, 2, 27_000), "Studio Mac", 19_000, slow)
        val states = listOf(
            State("1-connecting", connecting, Phase.Connecting),
            State("2-still-trying", describeConnection(progress(ConnectionProgress.Step.Reaching, 3), "Studio Mac", 41_000, slow), Phase.Unreachable),
            State("3-cannot-reach", cannotReach, Phase.Unreachable),
            State("4-phone-control-off", describeProblem(Phase.Disabled, "Studio Mac", "Phone control is off.")!!, Phase.Disabled),
            State("5-busy", describeProblem(Phase.Busy, "Studio Mac", null)!!, Phase.Busy),
            State("6-update-needed", describeProblem(Phase.Incompatible, "Studio Mac", null)!!, Phase.Incompatible),
            State("7-not-recognised", describeProblem(Phase.Revoked, "Studio Mac", "This phone is not paired.")!!, Phase.Revoked),
            State("8-banner-reconnecting", connecting, Phase.Connecting, banner = true),
            State("9-banner-cannot-reach", cannotReach, Phase.Unreachable, banner = true),
        )

        var shown by mutableStateOf(states.first())
        var appearance by mutableStateOf(Appearance.Light)
        compose.setContent {
            SovraTheme(appearance) {
                key(shown, appearance) {
                    Box(Modifier.fillMaxSize().background(LocalPalette.current.canvas).safeDrawingPadding().padding(horizontal = Space.medium, vertical = Space.small)) {
                        val state = shown
                        if (state.banner) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                ConnectionBanner(state.view, "Studio Mac") {}
                                Card(Modifier.alpha(0.5f)) {
                                    SText("Quiet café for tomorrow", style = Type.sectionTitle)
                                    SText("Done. A table for two at Fern & Co., tomorrow at 10:00. I added it to your calendar.", tone = TextTone.Secondary)
                                }
                            }
                        } else {
                            ConnectionScreen(state.view, state.phase, null, developer = false, onAction = {})
                        }
                    }
                }
            }
        }
        for (look in listOf(Appearance.Light, Appearance.Dark)) {
            for (state in states) {
                compose.runOnUiThread {
                    shown = state
                    appearance = look
                }
                Thread.sleep(900)
                val name = "connection-${state.name}-${if (look == Appearance.Dark) "dark" else "light"}.png"
                File(out, name).outputStream().use {
                    compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
    }
}
