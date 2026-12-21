package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.*
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.security.MessageDigest
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise the production dialog/browser through real Activity configuration changes.
 * The in-memory page deliberately has no save handler: its draft can survive only if
 * Android retains the browser, not by silently reopening a last-saved copy.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class WorkspaceContinuityTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun rotationKeepsTheBrowserAndUnfinishedDraft() {
        val activity = compose.activity
        val name = "workspace-resize-${UUID.randomUUID()}"
        val context = object : ContextWrapper(activity) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val network = ResizeDesktop()
        val mcp = InstrumentationRegistry.getArguments().getString("mcpContinuity") == "true"
        val control = File(activity.filesDir, "workspace-continuity").apply { deleteRecursively(); mkdirs() }
        lateinit var store: RemoteStore
        compose.runOnUiThread {
            val storage = Storage(context)
            assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Resize test", 1)))
            store = RemoteStore(storage) { network }
            activity.setContent {
                SovraTheme(Appearance.Light) {
                    PluginWorkspaceView(Skill("resize", "Resize test", "", "", "org.sovra.test.resize"), store) {}
                }
            }
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun shell(command: String) {
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
        }
        val originalAutoRotation = Settings.System.getInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
        val originalRotation = Settings.System.getInt(activity.contentResolver, Settings.System.USER_ROTATION, 0)
        val initialRotation = activity.window.decorView.display.rotation
        val quarterTurn = initialRotation == Surface.ROTATION_90 || initialRotation == Surface.ROTATION_270
        val naturalLandscape = (activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) != quarterTurn
        try {
            // Let the matrix's actual display profile choose its starting orientation.
            // A portrait request would keep compact screens in portrait and prevent the
            // display rotation below from delivering a real Activity configuration change.
            compose.runOnUiThread { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
            shell("settings put system accelerometer_rotation 0")
            compose.waitUntil(15_000) { browser() != null }
            val original = checkNotNull(browser())
            compose.waitUntil(15_000) { script(original, "document.getElementById('notes') !== null") == "true" }
            if (mcp) {
                File(control, "ready").writeText("")
                compose.waitUntil(30_000) { File(control, "typed").exists() }
            } else {
                script(original, "document.getElementById('notes').value='Unfinished trading note'; document.getElementById('notes').focus(); window.scrollTo(0,160)")
            }
            assertEquals("\"Unfinished trading note\"", script(original, "document.getElementById('notes').value"))
            val baseline = script(original, "JSON.stringify({text:document.getElementById('notes').value,focus:document.activeElement.id,scroll:scrollY})")
            for (expected in listOf(Configuration.ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_PORTRAIT)) {
                val landscape = expected == Configuration.ORIENTATION_LANDSCAPE
                val rotation = if (landscape == naturalLandscape) Surface.ROTATION_0 else Surface.ROTATION_90
                shell("settings put system user_rotation $rotation")
                shell("cmd window user-rotation -d 0 lock $rotation")
                compose.waitUntil(15_000) { compose.activity.window.decorView.display.rotation == rotation }
                compose.waitUntil(15_000) { compose.activity.resources.configuration.orientation == expected }
                compose.waitForIdle()
                assertSame("Rotation must retain the Activity hosting the workspace", activity, compose.activity)
                assertSame("Rotation must not reopen the workspace browser", original, browser())
                assertEquals(baseline, script(original, "JSON.stringify({text:document.getElementById('notes').value,focus:document.activeElement.id,scroll:scrollY})"))
                assertEquals(1, network.opens)
                if (mcp) {
                    val step = if (expected == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait"
                    File(control, step).writeText("")
                    compose.waitUntil(30_000) { File(control, "$step-inspected").exists() }
                }
            }
        } finally {
            shell("settings put system user_rotation $originalRotation")
            shell("settings put system accelerometer_rotation $originalAutoRotation")
            shell(if (originalAutoRotation == 1) "cmd window user-rotation -d 0 free" else "cmd window user-rotation -d 0 lock $originalRotation")
            compose.runOnUiThread { activity.setContent {}; store.stopLive() }
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
            control.deleteRecursively()
        }
    }

    private fun browser(): WebView? {
        fun find(view: View): WebView? {
            if (view is WebView && view.tag == "sovra-plugin-workspace") return view
            if (view is ViewGroup) for (index in 0 until view.childCount) find(view.getChildAt(index))?.let { return it }
            return null
        }
        var found: WebView? = null
        compose.runOnUiThread { found = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull(::find) }
        return found
    }

    private fun script(view: WebView, source: String): String {
        val done = CountDownLatch(1)
        var result = ""
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view.evaluateJavascript(source) { result = it; done.countDown() }
        }
        assertTrue("Browser evaluation must complete", done.await(5, TimeUnit.SECONDS))
        return result
    }
}

private class ResizeDesktop : PhoneTransport {
    var opens = 0
    private val html = """<!doctype html><html><meta name="viewport" content="width=device-width,initial-scale=1"><body style="min-height:2500px"><div style="height:180px"></div><label>My notes<textarea id="notes"></textarea></label></body></html>"""
    private val hash = MessageDigest.getInstance("SHA-256").digest(html.toByteArray()).joinToString("") { "%02x".format(it) }
    override fun deviceId() = "ab".repeat(32)
    override suspend fun close() = Unit
    override suspend fun connect(address: PeerAddress): DesktopConnection = object : DesktopConnection {
        private var closed = false
        override fun peer() = DESKTOP
        override fun isClosed() = closed
        override fun close() { closed = true }
        override suspend fun request(json: String, replyWaitSeconds: UInt): String {
            val operation = Json.parseToJsonElement(json).jsonObject.getValue("operation").jsonObject
            if (operation["op"]?.jsonPrimitive?.content == "hello") return """{"status":"ready","version":1,"generation":"${"01".repeat(32)}","session":"${"03".repeat(32)}","max_request_bytes":262144,"max_response_bytes":8388608}"""
            val action = operation.getValue("request").jsonObject.getValue("action").jsonPrimitive.content
            val value = when (action) {
                "open" -> {
                    opens++
                    buildJsonObject {
                        put("workspace", 7); put("plugin_id", "org.sovra.test.resize"); put("package_sha256", "a".repeat(64)); put("bridge", "/* test page has no host calls */")
                        put("package", buildJsonObject {
                            put("manifest", buildJsonObject {
                                put("api_version", 3); put("state_version", 1); put("title", "Resize test"); put("entry", "workspace/index.html")
                                put("assets", buildJsonObject { put("workspace/index.html", hash) })
                            })
                            put("assets", buildJsonObject { put("workspace/index.html", html) })
                        })
                    }
                }
                "close" -> buildJsonObject {}
                else -> error("Unexpected workspace operation: $action")
            }
            return buildJsonObject { put("status", "result"); put("value", value) }.toString()
        }
    }
}
