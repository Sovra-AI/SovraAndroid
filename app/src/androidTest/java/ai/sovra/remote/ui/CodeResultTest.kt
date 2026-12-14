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
import androidx.compose.ui.test.onNodeWithText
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
            runBlocking(Dispatchers.Main) { store.refresh() }
            compose.runOnUiThread {
                activity.setContent {
                    SovraTheme(Appearance.Light) {
                        Box(Modifier.fillMaxSize().background(LocalPalette.current.canvas).safeDrawingPadding().padding(Space.medium)) {
                            CodePanel(store, snapshot, true, { _, _ -> })
                        }
                    }
                }
            }
            val button = compose.onNodeWithText("Open website")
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
