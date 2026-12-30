package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.CodeFixtures
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.desktopAddress
import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CodeResultTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun runningTurnReplacesItsInlinePicture() {
        val activity = compose.activity
        val name = "code-preview-" + UUID.randomUUID()
        val isolated = object : ContextWrapper(activity) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        fun pixels(color: Int): String {
            val bitmap = android.graphics.Bitmap.createBitmap(60, 40, android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color)
            val out = java.io.ByteArrayOutputStream()
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
        }
        val frames = listOf(pixels(android.graphics.Color.RED), pixels(android.graphics.Color.BLUE))
        val version = java.util.concurrent.atomic.AtomicInteger(0)
        val desktop = FakeDesktop().apply {
            paired = true
            onRead = { query ->
                val current = version.get()
                when (query["kind"]?.jsonPrimitive?.content) {
                    "outputs" -> buildJsonObject {
                        putJsonArray("outputs") {}
                        putJsonArray("previews") { addJsonObject {
                            put("id", "frame"); put("kind", "preview_png"); put("title", "Visual preview · step 1")
                            put("file_name", "preview.png"); put("updated_at_ms", current + 12)
                        } }
                    }
                    "output" -> buildJsonObject {
                        put("id", "frame"); put("updated_at_ms", current + 12); put("offset", 0)
                        put("text", frames[current]); put("next", JsonNull)
                    }
                    else -> null
                }
            }
        }
        val original = CodeFixtures.observed(CodeFixtures.WORKING)
        val snapshot = original.copy(codeSession = "preview-test", elements = original.elements.map {
            if (it.role == "Article") it.copy(role = "Note", label = "Visual preview · step 1", bounds = it.bounds.copy(y = 637.0, height = 18.0)) else it
        })
        val storage = Storage(isolated)
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Preview computer", 1)))
        val store = RemoteStore(storage) { desktop.transport() }
        desktop.show(snapshot)
        try {
            runBlocking(Dispatchers.Main) { store.pullConnection() }
            compose.runOnUiThread {
                activity.setContent {
                    SovraTheme(Appearance.Light) { CodePanel(store, snapshot, true, { _, _ -> }) }
                }
            }
            val picture = compose.onNodeWithContentDescription("Screenshot of the work in progress")
            for (index in frames.indices) {
                version.set(index)
                compose.waitUntil(20_000) {
                    runCatching {
                        val pixels = picture.captureToImage().toPixelMap()
                        val center = pixels[pixels.width / 2, pixels.height / 2]
                        if (index == 0) center.red > 0.9f && center.blue < 0.1f
                        else center.blue > 0.9f && center.red < 0.1f
                    }.getOrDefault(false)
                }
            }
        } finally {
            compose.runOnUiThread { activity.setContent {}; store.stopLive() }
            isolated.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test fun openWebsiteHandsTheCompleteResultToTheBrowser() {
        val activity = compose.activity
        val name = "code-result-" + UUID.randomUUID()
        val isolated = object : ContextWrapper(activity) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val html = """<meta name="viewport" content="width=device-width,initial-scale=1"><style>body{background:#e9f3e8;color:#163820;font:18px sans-serif;padding:16px}</style><h1>Garden visits</h1><button onclick="this.textContent=1">Count</button>"""
        val desktop = FakeDesktop().apply {
            paired = true
            onRead = { query ->
                when (query["kind"]?.jsonPrimitive?.content) {
                    "outputs" -> Json.parseToJsonElement("""{"outputs":[{"id":"garden","title":"Garden visits","kind":"webpage","file_name":"Garden.html","updated_at_ms":12}]}""").jsonObject
                    "output" -> buildJsonObject {
                        put("id", "garden"); put("updated_at_ms", 12); put("offset", 0)
                        put("next", JsonNull); put("text", html)
                    }
                    else -> null
                }
            }
        }
        val storage = Storage(isolated)
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Garden computer", 1)))
        val store = RemoteStore(storage) { desktop.transport() }
        val snapshot = CodeFixtures.observed(CodeFixtures.DONE).copy(codeSession = "garden-chat")
        desktop.show(snapshot)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val opened = AtomicReference<Uri?>()
        val browser = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_VIEW || intent.data?.host != "127.0.0.1") return null
                opened.set(intent.data)
                return Instrumentation.ActivityResult(Activity.RESULT_OK, null)
            }
        }
        instrumentation.addMonitor(browser)
        try {
            runBlocking(Dispatchers.Main) { store.pullConnection() }
            compose.runOnUiThread {
                activity.setContent {
                    SovraTheme(Appearance.Light) {
                        Box(Modifier.fillMaxSize().background(LocalPalette.current.canvas).safeDrawingPadding().padding(Space.medium)) {
                            CodePanel(store, snapshot, true, { _, _ -> })
                        }
                    }
                }
            }
            // "Open it" where the turn ended says its whole name; the pane beside the conversation shows it.
            val button = compose.onAllNodes(hasText("Open website") or hasContentDescription("Open website")).onFirst()
            compose.waitUntil(15_000) { runCatching { button.fetchSemanticsNode() }.isSuccess }
            if (InstrumentationRegistry.getArguments().getString("driveResult") != "true") button.performClick()
            compose.waitUntil(60_000) { opened.get() != null }
            val url = checkNotNull(opened.get())
            val response = Socket("127.0.0.1", url.port).use {
                it.soTimeout = 3000
                it.getOutputStream().write("GET ${url.encodedPath} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                it.getInputStream().bufferedReader().readText()
            }
            assertTrue(response.startsWith("HTTP/1.1 200 OK"))
            assertEquals(html, response.substringAfter("\r\n\r\n"))
        } finally {
            instrumentation.removeMonitor(browser)
            compose.runOnUiThread { activity.setContent {}; store.stopLive() }
            isolated.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
